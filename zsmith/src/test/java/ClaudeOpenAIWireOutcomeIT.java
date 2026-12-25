import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import com.sun.net.httpserver.HttpServer;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.claude.entity.ClaudeAPICallEvent;
import airhacks.zsmith.telemetry.boundary.EventLog;

/// Traces telemetry spec R2.9 — see src/main/java/airhacks/zsmith/telemetry/package-info.java
///
/// A model the `claude` component speaks to in the OpenAI format, as NVIDIA Nemotron on Bedrock.
/// In a file of its own because the model is resolved once per JVM.

void main() throws Exception {
    var stub = HttpServer.create(new InetSocketAddress(0), 0);
    stub.createContext("/v1/messages", exchange -> {
        exchange.getRequestBody().readAllBytes();
        var bytes = """
                {"choices":[{"message":{"role":"assistant","content":"half an"},"finish_reason":"length"}]}
                """.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    });
    stub.start();
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.model", "nvidia.nemotron-super-3-120b");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(stub.getAddress().getPort()));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");

    var file = Files.createTempFile("zsmith-openai-wire", ".jfr");
    try (var recording = new Recording()) {
        recording.start();
        new Agent("openai-wire-agent", "prompt").chat("go");
        recording.stop();
        recording.dump(file);

        // R2.9 — The BC shall report why the model stopped on a run's terminal turn.
        var report = EventLog.replay(file).values().iterator().next();
        assert "max_tokens".equals(report.stopReason()) : "R2.9 — expected the cut-off answer named, got: " + report;

        var call = RecordingFile.readAllEvents(file).stream()
                .filter(event -> ClaudeAPICallEvent.NAME.equals(event.getEventType().getName()))
                .findFirst().orElseThrow();
        assert "max_tokens".equals(call.getString("stopReason")) : "expected the call to name it as well, got: " + call;
    } finally {
        stub.stop(0);
        Files.deleteIfExists(file);
    }
}
