import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.agent.entity.AgentTurnEvent;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;
import airhacks.zsmith.transcripts.entity.Transcript;

/// Traces agent spec R2.23, R2.24 and R6.2 —
/// see src/main/java/airhacks/zsmith/agent/package-info.java

static final String FAILING = "session-failing";
static final String TRANSPORT_SESSION = "transport-session";

void main() throws Exception {
    var home = Files.createTempDirectory("zsmith-session");
    System.setProperty("user.home", home.toString());
    // must precede the first Agent: the configuration cache snapshots system properties on load
    System.setProperty(TranscriptLog.ENABLED, "true");

    var stub = HttpServer.create(new InetSocketAddress(0), 0);
    stub.createContext("/v1/messages", this::handle);
    stub.start();
    configureStubbedLLM(stub.getAddress().getPort());
    try (var recording = new Recording()) {
        recording.enable(AgentTurnEvent.NAME);
        recording.start();
        keepsTheSessionWhileTheConversationContinues();
        opensASessionWhenMemoryIsCleared();
        opensASessionForAnInheritedHistory();
        separatesTheSessionsOfAServedAgent();
        recording.stop();

        var file = home.resolve("sessions.jfr");
        recording.dump(file);
        recordsTheSessionOnEveryTurn(sessionsByRun(file));
    } catch (Throwable failure) {
        failure.printStackTrace();
        System.exit(1);
    }
    // a served agent keeps its server threads alive, so the JVM would never end on its own
    System.exit(0);
}

// R2.23 — The BC shall give every run of one conversation the same session identifier, which is the
// run identifier of the run that opened the conversation.
void keepsTheSessionWhileTheConversationContinues() {
    var agent = new Agent("continued", "prompt");
    agent.chat("one");
    agent.withMaxIterations(3).chat("two");
    agent.chat(FAILING); // the question stays in the conversation, so the next run continues it
    agent.chat("four");
    agent.rate(true, "ok");
    var transcripts = transcripts("continued");
    assertSessions("R2.23", transcripts, 0, 0, 0, 0);
}

// R6.2 — When memory is cleared, the BC shall open a new session with the next run.
void opensASessionWhenMemoryIsCleared() {
    var agent = new Agent("cleared", "prompt");
    agent.chat("one");
    agent.clearMemory();
    agent.chat("two");
    agent.chat("three");
    assertSessions("R6.2", transcripts("cleared"), 0, 1, 1);
}

// R2.23 — no run of this agent opened the conversation, so the first one to continue it names it
void opensASessionForAnInheritedHistory() {
    var agent = new Agent("inherited", "prompt");
    agent.memory().addUserMessage("said before");
    agent.memory().addAssistantMessage("answered before");
    agent.chat("one");
    agent.chat("two");
    assertSessions("R2.23", transcripts("inherited"), 0, 0);
}

// R2.23 — two callers of a served agent hold two conversations
void separatesTheSessionsOfAServedAgent() throws Exception {
    int port;
    try (var probe = new ServerSocket(0)) {
        port = probe.getLocalPort();
    }
    new Agent("served", "prompt").withHttpServer(port);
    try (var client = HttpClient.newHttpClient()) {
        for (var session : List.of("alpha", "beta", "alpha", "beta")) {
            var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/chat"))
                    .header("X-Session-Id", TRANSPORT_SESSION + "-" + session)
                    .POST(BodyPublishers.ofString("hello"))
                    .build(), BodyHandlers.ofString());
            assert response.statusCode() == 200 : "test setup expected 200 but got " + response.statusCode();
        }
    }
    var transcripts = transcripts("served");
    assertSessions("R2.23", transcripts, 0, 1, 0, 1);
    assert transcripts.stream().noneMatch(transcript -> transcript.toFields().toString().contains(TRANSPORT_SESSION))
            : "the session identifier of the transport lets others continue the conversation, yet it was stored";
}

// R2.24 — The BC shall record the session identifier on every turn and, where transcript storage is
// enabled, on the transcript.
void recordsTheSessionOnEveryTurn(Map<String, String> recorded) {
    var stored = new HashMap<String, String>();
    for (var agent : List.of("continued", "cleared", "inherited", "served")) {
        transcripts(agent).forEach(transcript -> stored.put(transcript.runId(), transcript.sessionId()));
    }
    assert stored.size() == 13 : "test setup expected 13 runs but got " + stored;
    assert stored.equals(recorded) : "R2.24 — the transcripts say %s, the turns %s".formatted(stored, recorded);
}

/// `openedBy` names, for every run in the order it ran, the position of the run that opened its session.
void assertSessions(String req, List<Transcript> transcripts, int... openedBy) {
    var expected = IntStream.of(openedBy).mapToObj(opening -> transcripts.get(opening).runId()).toList();
    var sessions = transcripts.stream().map(Transcript::sessionId).toList();
    assert expected.equals(sessions) : "%s — expected the sessions %s but got %s".formatted(req, expected, sessions);
}

static List<Transcript> transcripts(String agent) {
    var log = TranscriptLog.forAgent(agent);
    return log.runIds().stream()
            .map(run -> log.read(run).orElseThrow())
            .sorted(Comparator.comparing(Transcript::timestamp))
            .toList();
}

static Map<String, String> sessionsByRun(Path file) throws IOException {
    var sessions = new HashMap<String, String>();
    for (var event : RecordingFile.readAllEvents(file)) {
        if (AgentTurnEvent.NAME.equals(event.getEventType().getName()))
            sessions.put(event.getString("runId"), event.getString("sessionId"));
    }
    return sessions;
}

void handle(HttpExchange exchange) throws IOException {
    var messages = new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))
            .getJSONArray("messages");
    var status = messages.get(messages.length() - 1).toString().contains(FAILING) ? 500 : 200;
    var content = new JSONArray().put(new JSONObject().put("type", "text").put("text", "done"));
    var bytes = new JSONObject().put("content", content).put("stop_reason", "end_turn").toString()
            .getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

void configureStubbedLLM(int port) {
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
}
