package TestCaseDroid.agent;

import java.io.ByteArrayOutputStream;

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
        return run(model, evidence, chinese).getString("text");
    }

    /** Structured receipt: validated output and usage metadata; never includes prompts or credentials. */
    public static com.alibaba.fastjson2.JSONObject run(String model, String evidence, boolean chinese)
            throws IOException, InterruptedException {
        long started = System.nanoTime();
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("Specify a model (provider/model) or set MSWEA_MODEL_NAME");
        }
        if (evidence.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Evidence exceeds 48 KiB. Select a shorter path.");
        }
        String python = System.getenv().getOrDefault("TCD_PYTHON", "python");
        JavaReviewTools tools = new JavaReviewTools(evidence);
        Path directory = Files.createTempDirectory("tcd-review-");
        Path script = directory.resolve("mini_swe_adapter.py");
        try (InputStream bridge = MiniSweAgent.class.getResourceAsStream("/agent/mini_swe_adapter.py")) {
            if (bridge == null) throw new IOException("Missing /agent/mini_swe_adapter.py in JAR");
            Files.copy(bridge, script);
            Process process = new ProcessBuilder(python, "-I", "-X", "utf8", script.toString())
                    .directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                String reply = communicate(process, tools.start(model), tools);
                var result = com.alibaba.fastjson2.JSON.parseObject(reply);
                String answer = result.getJSONObject("answer").toJSONString();
                String checked = tools.finish(answer, chinese);
                result.put("text", checked);
                result.put("elapsedMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                result.put("protocol", JavaReviewTools.PROTOCOL);
                result.put("tools", tools.audit());
                return result;
            } finally {
                if (process.isAlive()) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        } finally {
            Files.deleteIfExists(script);
            Files.deleteIfExists(directory);
        }
    }

    private static String receive(InputStream fromAgent) throws IOException {
        var line = new ByteArrayOutputStream();
        while (line.size() <= 65536) {
            int c = fromAgent.read();
            if (c == -1) throw new IOException("Agent closed the tool channel");
            if (c == '\n') return line.toString(StandardCharsets.UTF_8).trim();
            line.write(c);
        }
        throw new IOException("Agent reply exceeds 64 KiB");
    }

    private static String communicate(Process process, String request, JavaReviewTools tools) throws IOException, InterruptedException {
        // Bound both pipe operations. A provider can hang even before reading stdin.
        FutureTask<String> exchange = new FutureTask<>(() -> {
            try (OutputStream input = process.getOutputStream();
                 InputStream output = new java.io.BufferedInputStream(process.getInputStream())) {
                String next = request;
                for (int i = 0; i <= 4; i++) {
                    input.write((next + "\n").getBytes(StandardCharsets.UTF_8));
                    input.flush();
                    String line = receive(output);
                    if (!line.startsWith("TOOL ")) return line;
                    next = tools.execute(line.substring(5));
                }
                throw new IOException("Tool budget exhausted");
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
