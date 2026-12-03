package pi;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Web UI: serves web/index.html and runs experiments for it.
 *
 *   java -cp out pi.PiWebServer      then open http://localhost:8080 (opened automatically)
 *
 * GET /                                       the page
 * GET /api/info                               {"cores": 16}
 * GET /api/run?points=N&threads=T&reps=R      runs sequential and parallel R times, returns JSON
 *
 * Uses the JDK's built-in HttpServer, so nothing extra is needed. Only listens on this computer.
 */
public class PiWebServer {

    private static final long MAX_POINTS = 2_000_000_000L;
    private static final int MAX_THREADS = 256;
    private static final int MAX_REPS = 50;

    private final PiEstimator sequential = new SequentialPiEstimator();
    private final PiEstimator parallel = new ParallelPiEstimator();
    private final Path page = Path.of("web", "index.html");

    public static void main(String[] args) throws IOException {
        Locale.setDefault(Locale.ROOT);
        boolean openBrowser = !(args.length > 0 && args[0].equals("--no-browser"));
        new PiWebServer().start(openBrowser);
    }

    private void start(boolean openBrowser) throws IOException {
        if (!Files.exists(page)) {
            System.err.println("Cannot find " + page.toAbsolutePath() + " - run this from the project folder.");
            return;
        }
        HttpServer server = null;
        int port = 8080;
        for (; port <= 8090 && server == null; port++) {
            try {
                server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
            } catch (BindException busy) {
                // port in use, try the next one
            }
        }
        if (server == null) {
            System.err.println("Ports 8080-8090 are all in use.");
            return;
        }
        server.createContext("/", this::handle);
        server.start();

        String url = "http://localhost:" + server.getAddress().getPort() + "/";
        System.out.println("Monte Carlo pi UI running at " + url);
        System.out.println("Press Ctrl+C here to stop it.");
        if (!openBrowser) {
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception e) {
            System.out.println("Open " + url + " in your browser.");
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            switch (path) {
                case "/", "/index.html" -> send(ex, 200, "text/html; charset=utf-8", Files.readString(page));
                case "/api/info" -> send(ex, 200, "application/json",
                        "{\"cores\":" + Runtime.getRuntime().availableProcessors() + "}");
                case "/api/run" -> send(ex, 200, "application/json", run(query(ex)));
                default -> send(ex, 404, "text/plain", "Not found");
            }
        } catch (IllegalArgumentException e) {
            send(ex, 400, "application/json", "{\"error\":\"" + e.getMessage().replace("\"", "'") + "\"}");
        } catch (RuntimeException e) {
            send(ex, 500, "application/json", "{\"error\":\"" + String.valueOf(e).replace("\"", "'") + "\"}");
        }
    }

    /** One experiment, same steps as the console mode: warm-up, then reps timed runs of each estimator. */
    private synchronized String run(Map<String, String> q) {
        long points = number(q, "points", 1, MAX_POINTS);
        int threads = (int) number(q, "threads", 1, MAX_THREADS);
        int reps = (int) number(q, "reps", 1, MAX_REPS);
        SimulationConfig config = new SimulationConfig(points, threads);

        sequential.estimatePi(config); // warm-up so the JIT compiles the loops
        parallel.estimatePi(config);

        StringBuilder trials = new StringBuilder();
        for (int i = 0; i < reps; i++) {
            long start = System.nanoTime();
            double seqPi = sequential.estimatePi(config);
            double seqMs = (System.nanoTime() - start) / 1e6;

            start = System.nanoTime();
            double parPi = parallel.estimatePi(config);
            double parMs = (System.nanoTime() - start) / 1e6;

            trials.append(i == 0 ? "" : ",").append(String.format(
                    "{\"seqPi\":%.10f,\"seqMs\":%.4f,\"parPi\":%.10f,\"parMs\":%.4f}", seqPi, seqMs, parPi, parMs));
        }
        return String.format("{\"points\":%d,\"threads\":%d,\"reps\":%d,\"cores\":%d,\"expectedError\":%.6e,\"trials\":[%s]}",
                points, threads, reps, Runtime.getRuntime().availableProcessors(),
                PiExperimentRunner.expectedError(points), trials);
    }

    // ------------------------------------------------------------------ small helpers

    private static long number(Map<String, String> q, String key, long min, long max) {
        String text = q.getOrDefault(key, "").replace(",", "").replace("_", "").trim();
        try {
            double value = Double.parseDouble(text);
            if (value == Math.floor(value) && value >= min && value <= max) {
                return (long) value;
            }
        } catch (NumberFormatException e) {
            // fall through
        }
        throw new IllegalArgumentException(String.format("%s must be a whole number from %,d to %,d", key, min, max));
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> map = new HashMap<>();
        String raw = ex.getRequestURI().getQuery();
        if (raw != null) {
            for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    map.put(pair.substring(0, eq), pair.substring(eq + 1));
                }
            }
        }
        return map;
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
