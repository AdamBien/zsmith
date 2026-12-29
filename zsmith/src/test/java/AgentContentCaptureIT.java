import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.agent.entity.PromptEvent;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.telemetry.boundary.EventCapture;
import airhacks.zsmith.tools.boundary.Tool;
import airhacks.zsmith.tools.entity.ToolInvocationEvent;
import airhacks.zsmith.tools.entity.ToolParametersEvent;

/// Traces agent spec R2.26, R2.27, R3.10, R3.11 and R3.12 and telemetry spec R4.9 and R4.10 —
/// see the package-info.java of `agent` and `telemetry` below src/main/java/airhacks/zsmith
///
/// The stubbed model asks for the tools its user message names, with a parameter no other text
/// contains, and ends the turn once it is handed results.

static final String SYSTEM = "You keep the system prompt secret-system.";
static final String PARAMETER = "secret-parameter";
static final String FAILING = "fail this run";

void main() throws Exception {
    var home = Files.createTempDirectory("zsmith-content");
    System.setProperty("user.home", home.toString());

    var server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/v1/messages", this::handle);
    server.start();
    configureStubbedLLM(server.getAddress().getPort());
    try {
        recordsNoContentUnlessAsked();
        recordsThePromptsOfARun();
        recordsThePromptsOfARunThatDiesInItsFirstTurn();
        recordsTheTaskOfASubAgent();
        recordsTheParametersOfEveryCall();
        recordsTheParametersOfSlowCallsOnly();
        capturesContentOnlyWhereConfigured();
    } finally {
        server.stop(0);
    }
}

// R2.27, R3.11 — Where no recording asks for prompts or tool parameters, the BC shall emit neither.
void recordsNoContentUnlessAsked() throws Exception {
    var events = record(_ -> {}, () -> agent("quiet").chat("echo"));
    assert !named(events, ToolInvocationEvent.NAME).isEmpty() : "the recording must see the run at all";
    assert contentOf(events).isEmpty() : "R2.27, R3.11 — nothing asked for content, got " + contentOf(events);
    for (var event : events) {
        if (event.getEventType().getName().startsWith("airhacks.zsmith."))
            assert !event.toString().contains("secret-") : "R2.27, R3.11 — content reached " + event;
    }
}

// R2.26 — with the agent, the run identifier, the system prompt as sent to the model, and the user message.
void recordsThePromptsOfARun() throws Exception {
    var events = record(this::withContent, () -> {
        var agent = agent("prompted");
        agent.chat("echo");
        agent.chat("and again");
    });
    var prompts = named(events, PromptEvent.NAME);
    assert prompts.size() == 2 : "R2.26 — one prompt event per run, got " + prompts.size();
    assert List.of("echo", "and again").equals(prompts.stream().map(e -> e.getString("userMessage")).toList())
            : "R2.26 — got " + prompts;
    for (var prompt : prompts) {
        assert "prompted".equals(prompt.getString("agentName")) : "R2.26 — got " + prompt;
        assert SYSTEM.equals(prompt.getString("systemPrompt")) : "R2.26 — got " + prompt;
    }
    var runs = prompts.stream().map(e -> e.getString("runId")).distinct().toList();
    assert runs.size() == 2 : "R2.26 — two runs, got " + runs;
    var invocation = named(events, ToolInvocationEvent.NAME).getFirst();
    assert runs.getFirst().equals(invocation.getString("runId")) : "R2.26 — the prompt must join the run it started";
}

// R2.26 — before the first turn, because a run that dies in it is one whose prompts are wanted
void recordsThePromptsOfARunThatDiesInItsFirstTurn() throws Exception {
    var events = record(this::withContent, () -> agent("dying").chat(FAILING));
    var prompts = named(events, PromptEvent.NAME);
    assert prompts.size() == 1 && FAILING.equals(prompts.getFirst().getString("userMessage"))
            : "R2.26 — a run whose first call failed must still name its prompts, got " + prompts;
}

// R2.26 — a delegated conversation is a conversation loop of its own
void recordsTheTaskOfASubAgent() throws Exception {
    var child = new Agent("child", "child prompt");
    var events = record(this::withContent, () -> new Agent("parent", SYSTEM).withSubAgent(child).chat("delegate"));
    var delegated = named(events, PromptEvent.NAME).stream()
            .filter(e -> "child".equals(e.getString("agentName")))
            .toList();
    assert delegated.size() == 1 : "R2.26 — the child ran once, got " + delegated;
    assert delegated.getFirst().getString("userMessage").contains(PARAMETER) : "R2.26 — got " + delegated;
    assert "child prompt".equals(delegated.getFirst().getString("systemPrompt")) : "R2.26 — got " + delegated;
}

// R3.10 — when a requested tool was executed or refused, the BC shall emit a parameters event with the
// input the model sent and what its invocation event says about the call.
void recordsTheParametersOfEveryCall() throws Exception {
    var events = record(this::withContent, () -> agent("calling").chat("echo parallel broken forbidden missing"));
    var parameters = named(events, ToolParametersEvent.NAME);
    var invocations = named(events, ToolInvocationEvent.NAME);
    assert parameters.size() == 5 && invocations.size() == 5
            : "R3.10 — five calls, got %d and %d".formatted(parameters.size(), invocations.size());

    for (var invocation : invocations) {
        var id = invocation.getString("toolUseId");
        var joined = parameters.stream().filter(e -> id.equals(e.getString("toolUseId"))).toList();
        assert joined.size() == 1 : "R3.10 — one parameters event for " + id + ", got " + joined;
        for (var field : List.of("agentName", "runId", "toolName", "outcome", "errorType")) {
            var expected = invocation.getString(field);
            var actual = joined.getFirst().getString(field);
            assert Objects.equals(expected, actual) : "R3.10 — %s of %s: expected %s, got %s"
                    .formatted(field, id, expected, actual);
        }
        assert invocation.getInt("iteration") == joined.getFirst().getInt("iteration") : "R3.10 — iteration of " + id;
        var sent = new JSONObject(joined.getFirst().getString("parameters"));
        assert PARAMETER.equals(sent.getString("task")) : "R3.10 — got " + sent;
    }
    var outcomes = parameters.stream().map(e -> e.getString("outcome")).sorted().toList();
    assert List.of("denied", "error", "not_available", "success", "success").equals(outcomes) : "R3.10 — got " + outcomes;
}

// R3.12 — Where a recording states a shortest duration, the BC shall emit a parameters event only
// for a call that took at least that long.
void recordsTheParametersOfSlowCallsOnly() throws Exception {
    var events = record(
            recording -> recording.enable(ToolParametersEvent.NAME).withThreshold(Duration.ofMillis(200)),
            () -> agent("slow").chat("echo sleepy"));
    var tools = named(events, ToolParametersEvent.NAME).stream().map(e -> e.getString("toolName")).toList();
    assert List.of("sleepy").equals(tools) : "R3.12 — only the slow call, got " + tools;
}

// telemetry R4.9 — Where content capture is enabled, when a capture is started, the BC shall include
// the prompt and the tool parameter events in it.
// telemetry R4.10 — Where content capture is not enabled, the BC shall start a capture without them.
void capturesContentOnlyWhereConfigured() throws Exception {
    System.setProperty(EventCapture.ENABLED, "true");
    ZCfg.loadBaseConfig("zsmith");
    var without = capture();
    assert !named(without, ToolInvocationEvent.NAME).isEmpty() : "R4.10 — the capture must hold the run";
    assert contentOf(without).isEmpty() : "R4.10 — got " + contentOf(without);

    System.setProperty(EventCapture.CONTENT_ENABLED, "true");
    ZCfg.loadBaseConfig("zsmith");
    var with = capture();
    assert named(with, PromptEvent.NAME).size() == 1 : "R4.9 — got " + contentOf(with);
    assert named(with, ToolParametersEvent.NAME).size() == 1 : "R4.9 — got " + contentOf(with);
}

List<RecordedEvent> capture() throws Exception {
    agent("captured").chat("echo");
    return RecordingFile.readAllEvents(EventCapture.stopRecording().orElseThrow());
}

void withContent(Recording recording) {
    recording.enable(PromptEvent.NAME);
    recording.enable(ToolParametersEvent.NAME);
}

List<RecordedEvent> record(Consumer<Recording> settings, Runnable work) throws Exception {
    var file = Files.createTempFile("content", ".jfr");
    try (var recording = new Recording(Configuration.getConfiguration("profile"))) {
        settings.accept(recording);
        recording.start();
        work.run();
        recording.stop();
        recording.dump(file);
        return RecordingFile.readAllEvents(file).stream()
                .sorted(Comparator.comparing(RecordedEvent::getStartTime))
                .toList();
    } finally {
        Files.deleteIfExists(file);
    }
}

List<RecordedEvent> named(List<RecordedEvent> events, String name) {
    return events.stream().filter(e -> name.equals(e.getEventType().getName())).toList();
}

List<RecordedEvent> contentOf(List<RecordedEvent> events) {
    return events.stream()
            .filter(e -> List.of(PromptEvent.NAME, ToolParametersEvent.NAME).contains(e.getEventType().getName()))
            .toList();
}

Agent agent(String name) {
    return new Agent(name, SYSTEM).withTools(
            Tool.of("echo", "Echoes", _ -> "ok"),
            new Parallel(),
            Tool.of("forbidden", "Never runs", _ -> "ok"),
            Tool.of("broken", "Throws", _ -> {
                throw new IllegalStateException("broken");
            }),
            Tool.of("sleepy", "Takes its time", _ -> {
                try {
                    Thread.sleep(400);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return "ok";
            }));
}

/// Runs on a virtual thread of its own, where nothing is inherited from the loop.
record Parallel() implements Tool {

    @Override
    public String toolName() {
        return "parallel";
    }

    @Override
    public String description() {
        return "Runs beside the others";
    }

    @Override
    public JSONObject inputSchema() {
        return Tool.emptySchema();
    }

    @Override
    public boolean parallel() {
        return true;
    }

    @Override
    public String execute(JSONObject input) {
        return "ok";
    }
}

static final List<String> CALLABLE = List.of("echo", "parallel", "broken", "forbidden", "missing", "sleepy", "delegate");

void handle(HttpExchange exchange) throws IOException {
    var request = new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    var messages = request.getJSONArray("messages");
    var last = messages.getJSONObject(messages.length() - 1).toString();
    var status = last.contains(FAILING) ? 500 : 200;
    var bytes = answer(last, request).getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

static String answer(String last, JSONObject request) {
    var content = new JSONArray();
    if (!last.contains("tool_result")) {
        for (var tool : CALLABLE) {
            if (last.contains(tool)) {
                var name = "delegate".equals(tool) ? request.getJSONArray("tools").getJSONObject(0).getString("name") : tool;
                content.put(new JSONObject().put("type", "tool_use").put("id", "toolu_" + tool).put("name", name)
                        .put("input", new JSONObject().put("task", PARAMETER)));
            }
        }
    }
    if (!content.isEmpty()) {
        return new JSONObject().put("content", content).put("stop_reason", "tool_use").toString();
    }
    content.put(new JSONObject().put("type", "text").put("text", "done"));
    return new JSONObject().put("content", content).put("stop_reason", "end_turn").toString();
}

void configureStubbedLLM(int port) {
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.model", "claude-opus-4-8");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
    System.setProperty("tools.permissions.default", "allow");
    System.setProperty("tools.permissions.forbidden", "deny");
}
