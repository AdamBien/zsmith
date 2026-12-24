import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.agent.entity.HarnessEvent;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.episodicmemory.boundary.EpisodicMemoryStore;
import airhacks.zsmith.episodicmemory.entity.Episode;
import airhacks.zsmith.episodicmemory.entity.MemoryType;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.tools.boundary.Tool;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;

/// Traces agent spec R2.18, R2.19, R2.20 and R2.21 —
/// see src/main/java/airhacks/zsmith/agent/package-info.java
///
/// Every variation runs a real loop against a stubbed endpoint and is told apart by its agent
/// name, so what is compared is what a recording of these runs would hold.

static final String PROMPT = "You are careful.";
static final String FAILING = "harness-failing";

void main() throws Exception {
    var home = Files.createTempDirectory("zsmith-harness");
    System.setProperty("user.home", home.toString());

    var server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/v1/messages", this::handle);
    server.start();
    configureStubbedLLM(server.getAddress().getPort());
    try {
        keepsNoTextUnlessTranscriptsAreEnabled(home);

        System.setProperty(TranscriptLog.ENABLED, "true");
        ZCfg.loadBaseConfig("zsmith");
        var harnesses = record(home);
        saysWhatARunRanOn(harnesses.get("base"));
        recordsTheHarnessOfARunThatDiesInItsFirstTurn(harnesses);
        identifiesAHarnessByItsParts(harnesses);
        ignoresRecalledMemories(harnesses);
        keepsTheTextUnderTheIdentifierTheTranscriptNames(harnesses.get("base"));
        survivesAHarnessThatCannotBeDetermined(harnesses);
    } finally {
        server.stop(0);
    }
}

Map<String, RecordedEvent> record(Path home) throws Exception {
    var file = home.resolve("harness.jfr");
    try (var recording = new Recording()) {
        recording.enable(HarnessEvent.NAME);
        recording.start();

        agent("base", PROMPT, "Echoes").chat("hello");
        agent("same", PROMPT, "Echoes").chat("something else entirely");
        agent("prompt", PROMPT + " Be brief.", "Echoes").chat("hello");
        agent("tool", PROMPT, "Echoes the input").chat("hello");
        agent("iterations", PROMPT, "Echoes").withMaxIterations(7).chat("hello");
        agent(FAILING, PROMPT, "Echoes").withSystemPrompt(FAILING).chat("hello");

        agent("skill", PROMPT, "Echoes").withSkillsFromDirectory(skill(home, "one", "Use zb.")).chat("hello");
        agent("skill-same", PROMPT, "Echoes").withSkillsFromDirectory(skill(home, "two", "Use zb.")).chat("hello");
        agent("skill-edited", PROMPT, "Echoes").withSkillsFromDirectory(skill(home, "three", "Use Maven.")).chat("hello");

        var empty = new EpisodicMemoryStore(home.resolve("empty-memory"));
        agent("memory-empty", PROMPT, "Echoes").withEpisodicMemory(empty).chat("hello");
        var filled = new EpisodicMemoryStore(home.resolve("filled-memory"));
        filled.store(Episode.of("the build uses zb", MemoryType.project));
        agent("memory-filled", PROMPT, "Echoes").withEpisodicMemory(filled).chat("hello");

        agent("undetermined", PROMPT, "Echoes").withTool(new Unversioned()).chat("hello");

        recording.stop();
        recording.dump(file);
    }
    var byAgent = new HashMap<String, RecordedEvent>();
    for (var event : RecordingFile.readAllEvents(file)) {
        if (!HarnessEvent.NAME.equals(event.getEventType().getName()))
            continue; // a recording always carries a few events of the JVM itself
        if (byAgent.put(event.getString("agentName"), event) != null)
            throw new AssertionError("R2.18 — one harness event per run, got two of " + event.getString("agentName"));
    }
    return byAgent;
}

// R2.18 — When a conversation loop begins, the BC shall emit an observable harness event with the
// run identifier, the framework version, the model provider, the model settings, the iteration
// limit, and one hash each of the instructions, the tool definitions and the loadable skills.
void saysWhatARunRanOn(RecordedEvent base) {
    assert !base.getString("runId").isBlank() : "R2.18 — the event must name its run";
    assert Agent.version.equals(base.getString("version")) : "R2.18 — got version " + base.getString("version");
    assert "claude".equals(base.getString("provider")) : "R2.18 — got provider " + base.getString("provider");
    assert base.getInt("maxIterations") == 100 : "R2.18 — got limit " + base.getInt("maxIterations");

    var parameters = new JSONObject(base.getString("parameters"));
    assert "claude-opus-4-8".equals(parameters.getString("model")) : "R2.18 — got parameters " + parameters;
    assert "high".equals(parameters.getJSONObject("output_config").getString("effort")) : "R2.18 — got parameters " + parameters;
    assert parameters.getInt("max_tokens") == 32_000 : "R2.18 — got parameters " + parameters;
    // a recording is handed around, so nothing said and nothing instructed may reach it
    assert !parameters.has("messages") && !parameters.has("system") : "R2.18 — content reached the event: " + parameters;
}

// R2.18 — before the first turn, because a run that dies in it has to say so too
void recordsTheHarnessOfARunThatDiesInItsFirstTurn(Map<String, RecordedEvent> harnesses) {
    assert harnesses.containsKey(FAILING) : "R2.18 — a run whose first call failed must still name its harness";
}

// R2.19 — The BC shall give two runs the same harness identifier exactly when all parts of the
// harness event other than the run are equal.
void identifiesAHarnessByItsParts(Map<String, RecordedEvent> harnesses) {
    same(harnesses, "base", "same");
    different(harnesses, "base", "prompt", "instructionsHash");
    different(harnesses, "base", "tool", "toolsHash");
    different(harnesses, "base", "iterations", null);
    same(harnesses, "skill", "skill-same");
    // the catalog entry is the same for both, only the body behind it was edited
    different(harnesses, "skill", "skill-edited", "skillsHash");
}

// R2.19 — and shall leave recalled memories out of the instructions it compares.
void ignoresRecalledMemories(Map<String, RecordedEvent> harnesses) {
    same(harnesses, "memory-empty", "memory-filled");
}

// R2.20 — Where transcript storage is enabled, the BC shall store the text behind the hashes once
// per harness identifier and name that identifier on the run's transcript.
void keepsTheTextUnderTheIdentifierTheTranscriptNames(RecordedEvent base) {
    var log = TranscriptLog.forAgent("base");
    var transcript = log.read(base.getString("runId")).orElseThrow();
    assert base.getString("harnessId").equals(transcript.harness())
            : "R2.20 — the transcript names " + transcript.harness() + ", the event " + base.getString("harnessId");

    var text = log.harness(transcript.harness()).orElseThrow();
    assert PROMPT.equals(text.get("instructions")) : "R2.20 — got instructions " + text.get("instructions");
    assert text.get("tools").contains("Echoes") : "R2.20 — got tools " + text.get("tools");
}

// R2.20 — Where transcript storage is enabled: the prompt is content, so it stays off the disk otherwise
void keepsNoTextUnlessTranscriptsAreEnabled(Path home) {
    agent("not-stored", PROMPT, "Echoes").chat("hello");
    var harnesses = home.resolve(".zsmith").resolve("not-stored").resolve("memory").resolve("harnesses");
    assert !Files.exists(harnesses) : "R2.20 — nothing asked for transcripts, yet text was written to " + harnesses;
}

// R2.21 — If the harness cannot be determined or stored, then the BC shall report the failure and
// continue the run.
void survivesAHarnessThatCannotBeDetermined(Map<String, RecordedEvent> harnesses) {
    assert !harnesses.containsKey("undetermined") : "R2.21 — the harness of this run cannot be determined";
    var log = TranscriptLog.forAgent("undetermined");
    var transcript = log.read(log.runIds().getFirst()).orElseThrow();
    assert "end_turn".equals(transcript.outcome()) : "R2.21 — the run must complete, got " + transcript.outcome();
    assert transcript.harness().isBlank() : "R2.21 — no harness is known, got " + transcript.harness();
}

/// Fails the first time its definition is asked for, which is when the harness is worked out,
/// and answers from then on, so the turn that follows can run.
static class Unversioned implements Tool {

    int asked;

    @Override
    public String toolName() {
        return "unversioned";
    }

    @Override
    public String description() {
        if (this.asked++ == 0)
            throw new IllegalStateException("no description yet");
        return "answers";
    }

    @Override
    public JSONObject inputSchema() {
        return Tool.emptySchema();
    }

    @Override
    public String execute(JSONObject input) {
        return "ok";
    }
}

Agent agent(String name, String prompt, String toolDescription) {
    return new Agent(name, prompt).withTool(Tool.of("echo", toolDescription, _ -> "ok"));
}

String skill(Path home, String folder, String body) throws IOException {
    var directory = home.resolve("skills-" + folder);
    var skill = Files.createDirectories(directory.resolve("building"));
    Files.writeString(skill.resolve("SKILL.md"), """
            ---
            name: building
            description: how to build
            ---
            %s
            """.formatted(body));
    return directory.toString();
}

void same(Map<String, RecordedEvent> harnesses, String left, String right) {
    var expected = harnesses.get(left).getString("harnessId");
    var actual = harnesses.get(right).getString("harnessId");
    assert expected.equals(actual) : "R2.19 — %s and %s ran on the same harness, got %s and %s"
            .formatted(left, right, expected, actual);
}

/// The named part has to be the only hash that moved, or the event would not say what changed.
void different(Map<String, RecordedEvent> harnesses, String left, String right, String changed) {
    var before = harnesses.get(left);
    var after = harnesses.get(right);
    assert !before.getString("harnessId").equals(after.getString("harnessId"))
            : "R2.19 — %s and %s ran on different harnesses".formatted(left, right);
    for (var part : List.of("instructionsHash", "toolsHash", "skillsHash")) {
        var moved = !before.getString(part).equals(after.getString(part));
        assert moved == part.equals(changed) : "R2.19 — between %s and %s, %s moved: %s"
                .formatted(left, right, part, moved);
    }
}

void handle(HttpExchange exchange) throws IOException {
    var request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    var status = request.contains(FAILING) ? 500 : 200;
    var bytes = endTurn("done").getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

static String endTurn(String text) {
    var content = new JSONArray().put(new JSONObject().put("type", "text").put("text", text));
    return new JSONObject().put("content", content).put("stop_reason", "end_turn").toString();
}

void configureStubbedLLM(int port) {
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.model", "claude-opus-4-8");
    System.setProperty("claude.effort", "high");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
    System.setProperty("tools.permissions.default", "allow");
}
