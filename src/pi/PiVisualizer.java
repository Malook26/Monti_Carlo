package pi;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Live visualization of the Monte Carlo estimate.
 *
 * <ul>
 *   <li>Left: random points in the unit square, blue inside the quarter circle, orange outside.</li>
 *   <li>Top right: the running estimate of pi against N, with the 95% band expected by chance.</li>
 *   <li>Bottom right: |error| against N on log-log axes, next to the expected 1/sqrt(N) line.</li>
 * </ul>
 *
 * Phase 1 draws the first {@value Simulation#DRAW_LIMIT} points one batch at a time so the audience
 * can watch them land. Phase 2 hands ever larger batches to {@link ParallelPiEstimator} (the
 * thread pool) and keeps adding them to the running total, so the curves reach 10^8 or 10^9 points.
 *
 * <pre>
 *   java -cp out pi.PiVisualizer                         open the window
 *   java -cp out pi.PiVisualizer --snapshot file.png     run to the target without a window, save PNG
 *   options: --threads T  --target N  --seed S
 * </pre>
 */
public final class PiVisualizer extends JFrame {

    private static final long serialVersionUID = 1L;

    private static final Color INK = new Color(0x1A202C);
    private static final Color MUTED = new Color(0x4A5568);
    private static final Color GRID = new Color(0xE2E8F0);
    private static final Color BORDER = new Color(0xA0AEC0);
    private static final Color BLUE = new Color(0x2B6CB0);
    private static final Color ORANGE = new Color(0xDD6B20);
    private static final Color BAND = new Color(43, 108, 176, 45);

    private static final Font TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 22);
    private static final Font STATS = new Font(Font.SANS_SERIF, Font.BOLD, 16);
    private static final Font TEXT = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    private static final Font CHART_TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 14);
    private static final Font TICK = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    private static final Font EXP = new Font(Font.SANS_SERIF, Font.PLAIN, 9);

    private static final String[] TARGETS = {"1,000,000", "10,000,000", "100,000,000", "1,000,000,000"};

    // ================================================================== simulation (no Swing)

    /** The running experiment. step() is called from one worker thread; getters are safe from any thread. */
    static final class Simulation implements AutoCloseable {
        static final int IMG = 600;
        static final long DRAW_LIMIT = 300_000;
        private static final int IN_RGB = BLUE.getRGB();
        private static final int OUT_RGB = ORANGE.getRGB();

        final BufferedImage image = new BufferedImage(IMG, IMG, BufferedImage.TYPE_INT_RGB);
        final int threads;
        final long target;
        private final Long seed;
        private final SplittableRandom rng;
        private final ParallelPiEstimator parallel = new ParallelPiEstimator();
        private final List<double[]> history = new ArrayList<>(); // {N, pi estimate}
        private long n;
        private long inside;
        private int poolBatches;
        private long lastBatch;

        Simulation(int threads, long target, Long seed) {
            if (threads < 1 || target < 1) {
                throw new IllegalArgumentException("threads and target must be positive");
            }
            this.threads = threads;
            this.target = target;
            this.seed = seed;
            this.rng = seed == null ? new SplittableRandom() : new SplittableRandom(seed);
            Graphics2D g = image.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG, IMG);
            g.dispose();
        }

        /** Adds one batch of points. Returns false once the target has been reached. */
        boolean step() {
            long n0;
            synchronized (this) {
                n0 = n;
            }
            if (n0 >= target) {
                return false;
            }
            long batch;
            long hits = 0;
            if (n0 < DRAW_LIMIT) {
                // phase 1: sample here and plot every point; batches grow ~8% so early noise is visible
                batch = Math.min(Math.max(1, n0 / 12), Math.min(DRAW_LIMIT, target) - n0);
                // big dots while there are few points, single pixels once the square fills up
                int dot = n0 < 3_000 ? 4 : n0 < 30_000 ? 2 : 1;
                synchronized (image) {
                    for (long i = 0; i < batch; i++) {
                        double x = rng.nextDouble();
                        double y = rng.nextDouble();
                        boolean hit = x * x + y * y <= 1.0;
                        if (hit) {
                            hits++;
                        }
                        int px = Math.min(IMG - dot, (int) (x * IMG));
                        int py = Math.min(IMG - dot, IMG - 1 - (int) (y * IMG));
                        int rgb = hit ? IN_RGB : OUT_RGB;
                        for (int dx = 0; dx < dot; dx++) {
                            for (int dy = 0; dy < dot; dy++) {
                                image.setRGB(px + dx, py + dy, rgb);
                            }
                        }
                    }
                }
            } else {
                // phase 2: batches grow 25% each and run on the thread pool
                batch = Math.min(Math.max(1, n0 / 4), target - n0);
                Long batchSeed = seed == null ? null : seed + 1 + poolBatches;
                hits = parallel.estimate(new SimulationConfig(batch, threads, 1, batchSeed)).insidePoints();
                poolBatches++;
            }
            synchronized (this) {
                n += batch;
                inside += hits;
                lastBatch = batch;
                history.add(new double[] {n, 4.0 * inside / n});
                return true;
            }
        }

        synchronized long[] counts() {
            return new long[] {n, inside, lastBatch};
        }

        synchronized List<double[]> historyCopy() {
            return new ArrayList<>(history);
        }

        synchronized boolean done() {
            return n >= target;
        }

        synchronized boolean drawing() {
            return n < DRAW_LIMIT;
        }

        @Override
        public void close() {
            parallel.close();
        }
    }

    // ================================================================== drawing (shared by window and PNG)

    static void render(Graphics2D g, int w, int h, Simulation sim) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);

        long[] c = sim.counts();
        long n = c[0];
        long inside = c[1];
        double pi = n == 0 ? Double.NaN : 4.0 * inside / n;

        g.setColor(INK);
        g.setFont(TITLE);
        g.drawString("Monte Carlo estimation of π", 20, 34);
        g.setFont(STATS);
        String stats = n == 0
                ? "N = 0"
                : String.format(Locale.ROOT, "N = %,d    π ≈ %.8f    |error| = %.2e    expected error (1 SE) ≈ %.2e",
                        n, pi, Math.abs(pi - Math.PI), se(n));
        g.drawString(stats, 20, 62);
        g.setFont(TEXT);
        g.setColor(MUTED);
        g.drawString(status(sim, n, c[2]), 20, 84);

        int top = 104;
        int s = Math.max(100, Math.min(h - top - 44, (int) (w * 0.42)));
        Rectangle square = new Rectangle(20, top, s, s);
        drawScatter(g, square, sim, n, inside);

        int rx = square.x + s + 40;
        int rw = Math.max(200, w - rx - 24);
        int gap = 34;
        int ch = (h - top - 16 - gap) / 2;
        drawPiChart(g, new Rectangle(rx, top, rw, ch), sim);
        drawErrorChart(g, new Rectangle(rx, top + ch + gap, rw, ch), sim);
    }

    private static String status(Simulation sim, long n, long lastBatch) {
        if (n == 0) {
            return String.format(Locale.ROOT, "Ready. Phase 1 plots the first %,d points; phase 2 runs the rest on a "
                    + "pool of %d threads (ParallelPiEstimator) up to N = %,d.", Simulation.DRAW_LIMIT, sim.threads, sim.target);
        }
        if (sim.done()) {
            return String.format(Locale.ROOT, "Done: N = %,d points (%d threads). The error shrinks like 1/√N: "
                    + "100× more points buys only 10× more accuracy.", n, sim.threads);
        }
        if (sim.drawing()) {
            return "Phase 1: plotting every point as it lands (blue = inside the quarter circle, orange = outside).";
        }
        return String.format(Locale.ROOT, "Phase 2: ParallelPiEstimator, %d threads, last batch %,d points (Callable tasks summed via Futures).",
                sim.threads, lastBatch);
    }

    private static void drawScatter(Graphics2D g, Rectangle sq, Simulation sim, long n, long inside) {
        synchronized (sim.image) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(sim.image, sq.x, sq.y, sq.width, sq.height, null);
        }
        g.setColor(INK);
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new Arc2D.Double(sq.x - sq.width, sq.y, 2.0 * sq.width, 2.0 * sq.height, 0, 90, Arc2D.OPEN));
        g.setStroke(new BasicStroke(1f));
        g.setColor(BORDER);
        g.drawRect(sq.x, sq.y, sq.width, sq.height);

        int y = sq.y + sq.height + 22;
        g.setFont(TEXT);
        g.setColor(BLUE);
        g.fillRect(sq.x, y - 10, 11, 11);
        g.setColor(INK);
        String in = String.format(Locale.ROOT, "inside %,d", inside);
        g.drawString(in, sq.x + 16, y);
        int x2 = sq.x + 16 + g.getFontMetrics().stringWidth(in) + 18;
        g.setColor(ORANGE);
        g.fillRect(x2, y - 10, 11, 11);
        g.setColor(INK);
        String out = String.format(Locale.ROOT, "outside %,d", n - inside);
        g.drawString(out, x2 + 16, y);
        if (n > Simulation.DRAW_LIMIT) {
            g.setColor(MUTED);
            String note = String.format(Locale.ROOT, "(first %,d plotted)", Simulation.DRAW_LIMIT);
            g.drawString(note, sq.x + sq.width - g.getFontMetrics().stringWidth(note), y);
        }
    }

    /** Draws the title and frame, the log-scale N axis, and returns the plotting rectangle. */
    private static Rectangle chartFrame(Graphics2D g, Rectangle r, String title, double maxLog) {
        g.setFont(CHART_TITLE);
        g.setColor(INK);
        g.drawString(title, r.x, r.y + 14);
        Rectangle p = new Rectangle(r.x + 64, r.y + 26, r.width - 64 - 12, r.height - 26 - 40);
        g.setFont(TICK);
        for (int k = 0; k <= (int) maxLog; k++) {
            int x = (int) Math.round(xPx(p, Math.pow(10, k), maxLog));
            g.setColor(GRID);
            g.drawLine(x, p.y, x, p.y + p.height);
            g.setColor(MUTED);
            drawPow10(g, k, x, p.y + p.height + 17, true);
        }
        g.setColor(MUTED);
        String label = "N, number of points (log scale)";
        g.drawString(label, p.x + (p.width - g.getFontMetrics().stringWidth(label)) / 2, p.y + p.height + 35);
        return p;
    }

    private static void drawPiChart(Graphics2D g, Rectangle r, Simulation sim) {
        double maxLog = Math.log10(sim.target);
        Rectangle p = chartFrame(g, r, "Estimate of π as N grows", maxLog);
        double lo = Math.PI - 0.5;
        double hi = Math.PI + 0.5;

        g.setFont(TICK);
        for (double v = 2.8; v < hi; v += 0.2) {
            int y = yLin(p, v, lo, hi);
            g.setColor(GRID);
            g.drawLine(p.x, y, p.x + p.width, y);
            g.setColor(MUTED);
            String t = String.format(Locale.ROOT, "%.1f", v);
            g.drawString(t, p.x - 8 - g.getFontMetrics().stringWidth(t), y + 4);
        }

        Shape oldClip = g.getClip();
        g.clip(p);
        // 95% band: pi +- 1.96 SE(N)
        Path2D band = new Path2D.Double();
        int steps = 240;
        for (int i = 0; i <= steps; i++) {
            double nn = Math.pow(10, maxLog * i / steps);
            double y = yLinD(p, Math.min(hi, Math.PI + 1.96 * se(nn)), lo, hi);
            if (i == 0) {
                band.moveTo(xPx(p, nn, maxLog), y);
            } else {
                band.lineTo(xPx(p, nn, maxLog), y);
            }
        }
        for (int i = steps; i >= 0; i--) {
            double nn = Math.pow(10, maxLog * i / steps);
            band.lineTo(xPx(p, nn, maxLog), yLinD(p, Math.max(lo, Math.PI - 1.96 * se(nn)), lo, hi));
        }
        band.closePath();
        g.setColor(BAND);
        g.fill(band);

        int yPi = yLin(p, Math.PI, lo, hi);
        g.setColor(INK);
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {6f, 5f}, 0f));
        g.drawLine(p.x, yPi, p.x + p.width, yPi);

        List<double[]> hist = sim.historyCopy();
        if (!hist.isEmpty()) {
            Path2D line = new Path2D.Double();
            boolean first = true;
            for (double[] pt : hist) {
                double x = xPx(p, pt[0], maxLog);
                double y = yLinD(p, Math.max(lo, Math.min(hi, pt[1])), lo, hi);
                if (first) {
                    line.moveTo(x, y);
                    first = false;
                } else {
                    line.lineTo(x, y);
                }
            }
            g.setColor(BLUE);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(line);
            double[] last = hist.get(hist.size() - 1);
            g.fillOval((int) xPx(p, last[0], maxLog) - 4, yLin(p, Math.max(lo, Math.min(hi, last[1])), lo, hi) - 4, 8, 8);
        }
        g.setClip(oldClip);
        g.setStroke(new BasicStroke(1f));
        g.setColor(BORDER);
        g.drawRect(p.x, p.y, p.width, p.height);

        g.setFont(TICK);
        g.setColor(INK);
        g.drawString("π", p.x + p.width + 3, yPi + 4);
        legend(g, p, new Color[] {BLUE, BAND.darker(), INK},
                new String[] {"running estimate", "95% range expected by chance (±1.96 SE)", "true π = 3.14159…"});
    }

    private static void drawErrorChart(Graphics2D g, Rectangle r, Simulation sim) {
        double maxLog = Math.log10(sim.target);
        Rectangle p = chartFrame(g, r, "Absolute error |estimate − π| (log-log)", maxLog);
        int yMinLog = (int) Math.floor(Math.log10(se(sim.target) / 10));
        int yMaxLog = 0;

        g.setFont(TICK);
        for (int k = yMinLog; k <= yMaxLog; k++) {
            int y = (int) Math.round(yLog(p, Math.pow(10, k), yMinLog, yMaxLog));
            g.setColor(GRID);
            g.drawLine(p.x, y, p.x + p.width, y);
            g.setColor(MUTED);
            drawPow10(g, k, p.x - 8, y + 4, false);
        }

        Shape oldClip = g.getClip();
        g.clip(p);
        Path2D ref = new Path2D.Double();
        int steps = 120;
        for (int i = 0; i <= steps; i++) {
            double nn = Math.pow(10, maxLog * i / steps);
            double y = yLog(p, Math.min(1.0, se(nn)), yMinLog, yMaxLog);
            if (i == 0) {
                ref.moveTo(xPx(p, nn, maxLog), y);
            } else {
                ref.lineTo(xPx(p, nn, maxLog), y);
            }
        }
        g.setColor(ORANGE);
        g.setStroke(new BasicStroke(2f));
        g.draw(ref);

        g.setColor(BLUE);
        for (double[] pt : sim.historyCopy()) {
            double err = Math.abs(pt[1] - Math.PI);
            if (err <= 0) {
                continue;
            }
            double y = yLog(p, Math.max(Math.pow(10, yMinLog), Math.min(1.0, err)), yMinLog, yMaxLog);
            g.fillOval((int) Math.round(xPx(p, pt[0], maxLog)) - 3, (int) Math.round(y) - 3, 6, 6);
        }
        g.setClip(oldClip);
        g.setStroke(new BasicStroke(1f));
        g.setColor(BORDER);
        g.drawRect(p.x, p.y, p.width, p.height);
        legend(g, p, new Color[] {BLUE, ORANGE},
                new String[] {"measured error", "expected error 1.64/√N (1 SE)"});
    }

    private static void legend(Graphics2D g, Rectangle p, Color[] colors, String[] labels) {
        g.setFont(TICK);
        FontMetrics fm = g.getFontMetrics();
        int w = 0;
        for (String s : labels) {
            w = Math.max(w, fm.stringWidth(s));
        }
        int bx = p.x + p.width - w - 34;
        int by = p.y + 8;
        int bh = labels.length * 17 + 8;
        g.setColor(new Color(255, 255, 255, 225));
        g.fillRect(bx, by, w + 26, bh);
        g.setColor(GRID);
        g.drawRect(bx, by, w + 26, bh);
        for (int i = 0; i < labels.length; i++) {
            int y = by + 17 + i * 17;
            g.setColor(colors[i]);
            g.fillRect(bx + 6, y - 9, 12, 10);
            g.setColor(INK);
            g.drawString(labels[i], bx + 22, y);
        }
    }

    /** Draws "10" with a raised exponent; centred on x when centred is true, else right-aligned at x. */
    private static void drawPow10(Graphics2D g, int k, int x, int baseline, boolean centred) {
        String exp = (k < 0 ? "−" : "") + Math.abs(k);
        g.setFont(TICK);
        int wb = g.getFontMetrics().stringWidth("10");
        g.setFont(EXP);
        int we = g.getFontMetrics().stringWidth(exp);
        int start = centred ? x - (wb + we) / 2 : x - wb - we;
        g.setFont(TICK);
        g.drawString("10", start, baseline);
        g.setFont(EXP);
        g.drawString(exp, start + wb, baseline - 6);
        g.setFont(TICK);
    }

    private static double se(double n) {
        return 4.0 * Math.sqrt((Math.PI / 4) * (1 - Math.PI / 4) / n);
    }

    private static double xPx(Rectangle p, double n, double maxLog) {
        return p.x + p.width * Math.log10(Math.max(1.0, n)) / maxLog;
    }

    private static double yLinD(Rectangle p, double v, double lo, double hi) {
        return p.y + p.height * (hi - v) / (hi - lo);
    }

    private static int yLin(Rectangle p, double v, double lo, double hi) {
        return (int) Math.round(yLinD(p, v, lo, hi));
    }

    private static double yLog(Rectangle p, double v, int minLog, int maxLog) {
        return p.y + p.height * (maxLog - Math.log10(v)) / (maxLog - minLog);
    }

    static void writePng(Simulation sim, File file, int w, int h) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            render(g, w, h, sim);
        } finally {
            g.dispose();
        }
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        ImageIO.write(img, "png", file);
    }

    // ================================================================== window

    private final Long seed;
    private final JButton startButton = new JButton("Start");
    private final JSpinner threadsSpinner;
    private final JComboBox<String> targetBox = new JComboBox<>(TARGETS);
    private final JPanel dashboard;
    private final Timer repaintTimer;
    private transient volatile Simulation sim;
    private volatile boolean running;
    private transient Thread worker;

    private PiVisualizer(int threads, long target, Long seed) {
        super("Monte Carlo π — live visualizer");
        this.seed = seed;
        this.sim = new Simulation(threads, target, seed);

        dashboard = new JPanel() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    render(g2, getWidth(), getHeight(), sim);
                } finally {
                    g2.dispose();
                }
            }
        };
        dashboard.setPreferredSize(new Dimension(1320, 740));

        threadsSpinner = new JSpinner(new SpinnerNumberModel(threads, 1, 256, 1));
        targetBox.setEditable(true);
        targetBox.setSelectedItem(String.format(Locale.ROOT, "%,d", target));

        JButton resetButton = new JButton("Reset");
        JButton saveButton = new JButton("Save PNG");
        startButton.addActionListener(e -> toggle());
        resetButton.addActionListener(e -> reset());
        saveButton.addActionListener(e -> save());
        threadsSpinner.addChangeListener(e -> reset());
        targetBox.addActionListener(e -> reset());

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        controls.add(startButton);
        controls.add(resetButton);
        controls.add(new JLabel("   Threads:"));
        controls.add(threadsSpinner);
        controls.add(new JLabel("   Target N:"));
        controls.add(targetBox);
        controls.add(saveButton);
        controls.add(new JLabel("   (changing threads or N restarts the run)"));

        setLayout(new BorderLayout());
        add(dashboard, BorderLayout.CENTER);
        add(controls, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                stopWorker();
                repaintTimer.stop();
                sim.close();
            }
        });

        repaintTimer = new Timer(40, e -> {
            dashboard.repaint();
            updateButton();
        });
        repaintTimer.start();
    }

    private void toggle() {
        if (running) {
            running = false;
        } else if (!sim.done()) {
            startWorker();
        }
        updateButton();
    }

    private void startWorker() {
        running = true;
        Simulation current = sim;
        worker = new Thread(() -> {
            try {
                while (running && current.step()) {
                    if (current.drawing()) {
                        Thread.sleep(30);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                        "Simulation failed: " + e, "Error", JOptionPane.ERROR_MESSAGE));
            } finally {
                running = false;
            }
        }, "pi-visualizer");
        worker.setDaemon(true);
        worker.start();
    }

    private void stopWorker() {
        running = false;
        Thread t = worker;
        if (t != null) {
            t.interrupt();
            try {
                t.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        worker = null;
    }

    private void reset() {
        Long target = InteractiveSession.parseCount(String.valueOf(targetBox.getSelectedItem()).trim());
        if (target == null || target < 10) {
            JOptionPane.showMessageDialog(this, "Target N must be a whole number of at least 10.");
            return;
        }
        stopWorker();
        Simulation old = sim;
        sim = new Simulation((Integer) threadsSpinner.getValue(), target, seed);
        old.close();
        updateButton();
        dashboard.repaint();
    }

    private void save() {
        File file = new File("results", "visualizer.png");
        try {
            writePng(sim, file, 1400, 800);
            JOptionPane.showMessageDialog(this, "Saved " + file.getAbsolutePath());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Could not save: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateButton() {
        if (sim.done()) {
            startButton.setText("Finished");
            startButton.setEnabled(false);
        } else {
            startButton.setEnabled(true);
            startButton.setText(running ? "Pause" : (sim.counts()[0] == 0 ? "Start" : "Resume"));
        }
    }

    // ================================================================== entry point

    public static void main(String[] args) throws IOException {
        Locale.setDefault(Locale.ROOT);
        int threads = Runtime.getRuntime().availableProcessors();
        long target = 100_000_000L;
        Long seed = null;
        String snapshot = null;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (i + 1 >= args.length) {
                throw new IllegalArgumentException(a + " needs a value (options: --threads --target --seed --snapshot)");
            }
            String v = args[++i];
            switch (a) {
                case "--threads" -> threads = Integer.parseInt(v);
                case "--target" -> {
                    Long t = InteractiveSession.parseCount(v);
                    if (t == null || t < 10) {
                        throw new IllegalArgumentException("--target must be a whole number >= 10");
                    }
                    target = t;
                }
                case "--seed" -> seed = Long.parseLong(v);
                case "--snapshot" -> snapshot = v;
                default -> throw new IllegalArgumentException("unknown option " + a
                        + " (options: --threads --target --seed --snapshot)");
            }
        }

        if (snapshot != null) {
            try (Simulation s = new Simulation(threads, target, seed)) {
                while (s.step()) {
                    // run to the target without a window
                }
                File file = new File(snapshot);
                writePng(s, file, 1400, 800);
                long[] c = s.counts();
                System.out.printf("N = %,d  pi = %.8f  -> %s%n", c[0], 4.0 * c[1] / c[0], file.getAbsolutePath());
            }
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("No display available. Use --snapshot file.png to save the picture instead.");
            return;
        }
        int t = threads;
        long n = target;
        Long sd = seed;
        SwingUtilities.invokeLater(() -> new PiVisualizer(t, n, sd).setVisible(true));
    }
}
