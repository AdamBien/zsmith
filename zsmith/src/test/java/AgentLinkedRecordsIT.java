import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.improvements.boundary.ImprovementLog;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;

/// Traces agent spec R2.22 — see src/main/java/airhacks/zsmith/agent/package-info.java —
/// and follows improvements spec R1.10 and R2.4 through a real loop.
///
/// A parent delegates twice to a child, and the child reports the same gap each time. What is
/// asserted is that the records can be walked: from the gap to the two conversations of the child,
/// and from those to the conversation that delegated them.

static final String PARENT = "linked-parent";
static final String CHILD = "linked-child";

void main() throws Exception {
    System.setProperty("user.home", Files.createTempDirectory("zsmith-linked").toString());
    // must precede the first Agent: the configuration cache snapshots system properties on load
    System.setProperty(TranscriptLog.ENABLED, "true");

    var server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/v1/messages", this::handle);
    server.start();
    configureStubbedLLM(server.getAddress().getPort());
    try {
        var child = new Agent(CHILD, "You are " + CHILD).withImprovementLog();
        var parent = new Agent(PARENT, "You are " + PARENT).withSubAgent(child);
        parent.chat("first");
        parent.chat("second");
        linksEveryRecord();
    } finally {
        server.stop(0);
    }
}

void linksEveryRecord() {
    var parents = TranscriptLog.forAgent(PARENT);
    var children = TranscriptLog.forAgent(CHILD);
    var delegating = Set.copyOf(parents.runIds());
    assert delegating.size() == 2 : "R2.22 — expected 2 delegating runs, got " + delegating;
    for (var run : delegating) {
        assert parents.read(run).orElseThrow().parentRunId().isEmpty()
                : "R2.22 — nobody delegated to " + run + ", yet its transcript names a parent";
    }

    var gaps = ImprovementLog.forAgent(CHILD).all();
    assert gaps.size() == 1 : "R2.4 — the same gap twice is one report, got " + gaps;
    var runs = gaps.getFirst().runs();
    assert runs.size() == 2 && Set.copyOf(runs).equals(Set.copyOf(children.runIds()))
            : "R1.10 — expected the runs " + children.runIds() + " of the child, got " + runs;

    var named = runs.stream().map(run -> children.read(run).orElseThrow().parentRunId()).toList();
    assert Set.copyOf(named).equals(delegating)
            : "R2.22 — expected the delegating runs " + delegating + ", got " + named;
}

/// Answers by who asks and what was said last: a request ending with a tool result is finished,
/// any other gets the one tool call its agent has to make.
void handle(HttpExchange exchange) throws IOException {
    var request = new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    var last = request.getJSONArray("messages").toList().getLast().toString();
    var body = last.contains("tool_result") ? endTurn()
            : request.get("system").toString().contains(CHILD) ? reportGap()
            : toolUse("delegate_to_" + CHILD, new JSONObject().put("task", "do it"));
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(200, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

static String reportGap() {
    return toolUse("report_improvement", new JSONObject()
            .put("artifact", "prompt")
            .put("observation", "does not say what 'it' is")
            .put("trigger", "asked to do it"));
}

static String toolUse(String name, JSONObject input) {
    var content = new JSONArray().put(new JSONObject()
            .put("type", "tool_use").put("id", "toolu_1").put("name", name).put("input", input));
    return new JSONObject().put("content", content).put("stop_reason", "tool_use").toString();
}

static String endTurn() {
    var content = new JSONArray().put(new JSONObject().put("type", "text").put("text", "done"));
    return new JSONObject().put("content", content).put("stop_reason", "end_turn").toString();
}

void configureStubbedLLM(int port) {
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
    System.setProperty("tools.permissions.default", "allow");
}
