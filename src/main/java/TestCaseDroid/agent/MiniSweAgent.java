package TestCaseDroid.agent;

import com.alibaba.fastjson.JSON;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Optional Python runtime. Only the reviewed evidence goes over stdin. */
public final class MiniSweAgent {
    public static final int MAX_BYTES = 48 * 1024;

    private MiniSweAgent() {}

    public static String review(String model, String evidence, boolean chinese) throws IOException, InterruptedException {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("Specify a model (provider/model) or set MSWEA_MODEL_NAME");
        }
        if (evidence.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Evidence exceeds 48 KiB. Select a shorter path.");
        }
        String python = System.getenv().getOrDefault("TCD_PYTHON", "python");
        String request = "{\"model\":" + JSON.toJSONString(model.trim())
                + ",\"language\":\"" + (chinese ? "Chinese" : "English") + "\",\"evidence\":" + evidence + "}";
        Path directory = Files.createTempDirectory("tcd-review-");
        Path script = directory.resolve("review.py");
        try (InputStream bridge = MiniSweAgent.class.getResourceAsStream("/agent/review.py")) {
            if (bridge == null) throw new IOException("Missing /agent/review.py in JAR");
            Files.copy(bridge, script);
            Process process = new ProcessBuilder(python, "-I", "-X", "utf8", script.toString())
                    .directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                return ReviewGuard.validate(evidence, communicate(process, request), chinese);
            } finally {
                if (process.isAlive()) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        } finally {
            Files.deleteIfExists(script);
            Files.deleteIfExists(directory);
        }
    }

    private static String communicate(Process process, String request) throws IOException, InterruptedException {
        // Bound both pipe operations. A provider can hang even before reading stdin.
        FutureTask<String> exchange = new FutureTask<>(() -> {
            try (OutputStream input = process.getOutputStream()) {
                input.write(request.getBytes(StandardCharsets.UTF_8));
            }
            try (InputStream output = process.getInputStream()) {
                byte[] bytes = output.readNBytes(65537);
                if (bytes.length > 65536) throw new IOException("Review exceeds 64 KiB");
                return new String(bytes, StandardCharsets.UTF_8).trim();
            }
        });
        Thread io = new Thread(exchange, "mini-swe-review");
        io.setDaemon(true);
        io.start();
        try {
            String result = exchange.get(120, TimeUnit.SECONDS);
            if (!process.waitFor(5, TimeUnit.SECONDS)) throw new IOException("Agent did not exit");
            if (result.startsWith("ERROR ")) throw new IOException(result.substring(6));
            if (process.exitValue() != 0 || !result.startsWith("OK ")) {
                throw new IOException("Agent unavailable. Check TCD_PYTHON and mini-swe-agent==2.4.6");
            }
            return result.substring(3);
        } catch (ExecutionException e) {
            throw new IOException("Agent I/O failed. Check TCD_PYTHON", e.getCause());
        } catch (TimeoutException e) {
            throw new IOException("Agent exceeded 120 seconds", e);
        } finally {
            exchange.cancel(true);
        }
    }
}
