import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jdk.jfr.Recording;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.diagnostics.boundary.RunDiagnostics;
import airhacks.zsmith.diagnostics.entity.Finding;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.telemetry.boundary.EventLog;
import airhacks.zsmith.telemetry.entity.RunReport;
import airhacks.zsmith.tools.boundary.Tool;

/// Traces agent spec R3.9, telemetry spec R2.3, R2.8, R2.9 and diagnostics spec R2.10, R2.12 — see
/// src/main/java/airhacks/zsmith/agent/package-info.java,
/// src/main/java/airhacks/zsmith/telemetry/package-info.java and
/// src/main/java/airhacks/zsmith/diagnostics/package-info.java
///
/// Runs a real agent into each way a run goes wrong and judges it from its recording alone. The
/// rules are stated elsewhere against events built by hand; what is left to check is that the
/// transports and the loop write what those rules read.

/// Status 0 stands for an endpoint that closes the connection without an answer.
record Scripted(int status, String body) {}

/// `kind` is the finding expected as a warning, `evidence` a part of what it rests on.
record Case(String req, String provider, String description, List<Scripted> script, String kind, String evidence) {}

record Diagnosis(RunReport report, List<Finding> findings) {}

volatile List<Scripted> script = List.of();
AtomicInteger served = new AtomicInteger();
List<JSONObject> requests = new CopyOnWriteArrayList<>();

void main() throws Exception {
    var stub = HttpServer.create(new InetSocketAddress(0), 0);
    stub.createContext("/v1/messages", this::handle);
    stub.createContext("/v1/chat/completions", this::handle);
    stub.start();
    configureStubbedLLM(stub.getAddress().getPort());
    try {
        namesWhatWentWrong();
        passesACleanRun();
        recordsAnErrorReportedAsText();
    } finally {
        stub.stop(0);
    }
}

void namesWhatWentWrong() throws Exception {
    var cases = List.of(
            new Case("R2.8/R2.10", "claude", "the API answers 500", List.of(new Scripted(500, "{}")),
                    "api-failures", "http_500"),
            new Case("R2.8/R2.10", "claude", "the connection drops", List.of(new Scripted(0, "")),
                    "api-failures", "1 of 1 calls"),
            new Case("R2.8/R2.10", "claude", "the answer is not JSON", List.of(new Scripted(200, "<html>")),
                    "api-failures", "1 of 1 calls"),
            new Case("R2.9/R2.12", "claude", "the answer is cut off", List.of(claude("max_tokens")),
                    "truncated", "max_tokens"),
            new Case("R2.9/R2.12", "claude", "the model refuses", List.of(claude("refusal")),
                    "refused", "refusal"),
            new Case("R2.8/R2.10", "openai", "the API answers 500", List.of(new Scripted(500, "{}")),
                    "api-failures", "http_500"),
            new Case("R2.8/R2.10", "openai", "the connection drops", List.of(new Scripted(0, "")),
                    "api-failures", "1 of 1 calls"),
            new Case("R2.9/R2.12", "openai", "the answer is cut off", List.of(openAI("length")),
                    "truncated", "max_tokens"),
            new Case("R2.9/R2.12", "openai", "the answer is filtered", List.of(openAI("content_filter")),
                    "refused", "refusal"));

    for (var c : cases) {
        var label = "%s %s: %s".formatted(c.req(), c.provider(), c.description());
        use(c.provider());
        var diagnosis = record(c.script());
        var finding = of(c.kind(), diagnosis)
                .orElseThrow(() -> new AssertionError(label + " — expected " + c.kind() + " but got: " + diagnosis));
        assert finding.severity() == Finding.Severity.WARNING && finding.evidence().contains(c.evidence())
                : label + " — expected a warning naming %s but got: %s".formatted(c.evidence(), finding);
        assert diagnosis.report().apiCalls() == 1 : label + " — the call was made: " + diagnosis;
    }
}

void passesACleanRun() throws Exception {
    use("claude");
    var diagnosis = record(List.of(claude("end_turn")));
    assert diagnosis.findings().stream().allMatch(finding -> finding.severity() == Finding.Severity.PASS)
            : "R2.10 — a run that worked must not be warned about: " + diagnosis;
}

// agent R3.9 — When a tool returns a text that opens with `Error:`, the BC shall record the
// invocation as `reported_error` and hand the text to the LLM as the tool returned it.
// telemetry R2.3 — `reported_error` when the tool answered with an error text.
void recordsAnErrorReportedAsText() throws Exception {
    use("claude");
    this.requests.clear();
    var diagnosis = record(List.of(claudeToolUse("missing"), claudeToolUse("present"), claude("end_turn")));

    assert Map.of("reported_error", 1).equals(diagnosis.report().failures()) && diagnosis.report().toolCalls() == 2
            : "R3.9 — expected one of two calls to have reported an error: " + diagnosis;
    assert of("tool-failures", diagnosis).orElseThrow().severity() == Finding.Severity.WARNING
            : "R3.9 — a tool that reported an error did not pass: " + diagnosis;

    var messages = this.requests.get(1).getJSONArray("messages");
    var result = messages.getJSONObject(messages.length() - 1).getJSONArray("content").getJSONObject(0);
    assert "Error: File not found".equals(result.getString("content")) && !result.has("is_error")
            : "R3.9 — the LLM must receive what the tool returned but got: " + result;
}

/// The configuration is read once, so a changed property counts only after it is loaded again.
static void use(String provider) {
    System.setProperty("llm.provider", provider);
    ZCfg.loadBaseConfig("zsmith");
}

Diagnosis record(List<Scripted> script) throws Exception {
    this.script = script;
    this.served.set(0);
    var file = Files.createTempFile("zsmith-outcomes", ".jfr");
    try (var recording = new Recording()) {
        recording.start();
        new Agent("outcome-agent", "prompt")
                .withTools(Tool.of("missing", "Reads a missing file", _ -> "Error: File not found"),
                        Tool.of("present", "Reads a file", _ -> "content"))
                .chat("go");
        recording.stop();
        recording.dump(file);
        return diagnosis(file);
    } finally {
        Files.deleteIfExists(file);
    }
}

Diagnosis diagnosis(Path file) {
    var reports = EventLog.replay(file);
    assert reports.size() == 1 : "expected one run in the recording but got: " + reports.keySet();
    return new Diagnosis(reports.values().iterator().next(), RunDiagnostics.diagnose(file));
}

Optional<Finding> of(String kind, Diagnosis diagnosis) {
    return diagnosis.findings().stream().filter(finding -> kind.equals(finding.kind())).findFirst();
}

static Scripted claude(String stopReason) {
    return new Scripted(200, new JSONObject()
            .put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "half an")))
            .put("stop_reason", stopReason)
            .toString());
}

static Scripted claudeToolUse(String toolName) {
    return new Scripted(200, new JSONObject()
            .put("content", new JSONArray().put(new JSONObject().put("type", "tool_use").put("id", "toolu_" + toolName)
                    .put("name", toolName).put("input", new JSONObject())))
            .put("stop_reason", "tool_use")
            .toString());
}

static Scripted openAI(String finishReason) {
    return new Scripted(200, new JSONObject()
            .put("choices", new JSONArray().put(new JSONObject()
                    .put("message", new JSONObject().put("role", "assistant").put("content", "half an"))
                    .put("finish_reason", finishReason)))
            .toString());
}

void handle(HttpExchange exchange) throws IOException {
    this.requests.add(new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
    var response = this.script.get(Math.min(this.served.getAndIncrement(), this.script.size() - 1));
    if (response.status() == 0) {
        exchange.close();
        return;
    }
    var bytes = response.body().getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(response.status(), bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

void configureStubbedLLM(int port) {
    System.setProperty("claude.model", "claude-opus-4-8");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
    System.setProperty("openai.scheme", "http");
    System.setProperty("openai.host", "localhost");
    System.setProperty("openai.port", String.valueOf(port));
    System.setProperty("tools.permissions.default", "allow");
}
