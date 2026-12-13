import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.agent.boundary.Agent;

/// Traces agent spec R5.3 — see src/main/java/airhacks/zsmith/agent/package-info.java
///
/// Needs the console's files on the classpath: `zbo/zsmith.jar`, or `src/main/resources`.

List<JSONObject> llmRequests = new CopyOnWriteArrayList<>();

void main() throws Exception {
    var stub = HttpServer.create(new InetSocketAddress(0), 0);
    stub.createContext("/v1/messages", this::handle);
    stub.start();
    configureStubbedLLM(stub.getAddress().getPort());
    try {
        consoleIsServedTogetherWithChat();
        consoleStaysOffUnlessSwitchedOn();
    } catch (Throwable failure) {
        failure.printStackTrace();
        System.exit(1);
    } finally {
        stub.stop(0);
    }
    // the servers keep non-daemon threads alive by design, so the IT must exit explicitly
    System.exit(0);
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
}

void handle(HttpExchange exchange) throws IOException {
    var request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    this.llmRequests.add(new JSONObject(request));
    var body = new JSONObject()
            .put("content", new JSONArray().put(new JSONObject()
                    .put("type", "text")
                    .put("text", "reply")))
            .put("stop_reason", "end_turn")
            .toString();
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

// R5.3 — Where the script switches the console on, the BC shall serve the console together
// with chat over HTTP.
void consoleIsServedTogetherWithChat() throws Exception {
    var port = freePort();
    new Agent("console-agent", "prompt").withConsole(port);

    try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
        var page = get(client, port, "/");
        if (page.statusCode() != 200 || !page.body().contains("<b-console"))
            throw new AssertionError("R5.3 — expected the console page at / but got %d: %s"
                    .formatted(page.statusCode(), page.body()));
        var module = get(client, port, "/console/boundary/Console.js");
        if (module.statusCode() != 200)
            throw new AssertionError("R5.3 — expected the console's modules but got " + module.statusCode());

        chat(client, port, "alpha", "a1");
        chat(client, port, "alpha", "a2");
        chat(client, port, "beta", "b1");
    }

    var alphaFollowUp = messageContents(requestWithLastMessage("a2"));
    if (!alphaFollowUp.contains("a1") || alphaFollowUp.contains("b1"))
        throw new AssertionError("R5.3 — expected chat beside the console to keep its sessions apart but got: "
                + alphaFollowUp);
}

// R5.3 — the console is an optional feature: an agent serving chat alone does not deliver it.
void consoleStaysOffUnlessSwitchedOn() throws Exception {
    var port = freePort();
    new Agent("chat-only-agent", "prompt").withHttpServer(port);

    try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
        var page = get(client, port, "/");
        if (page.statusCode() != 404)
            throw new AssertionError("R5.3 — expected no console without the switch but got " + page.statusCode());
        chat(client, port, "gamma", "g1");
    }
}

int freePort() throws IOException {
    try (var probe = new ServerSocket(0)) {
        return probe.getLocalPort();
    }
}

HttpResponse<String> get(HttpClient client, int port, String path) throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build();
    return client.send(request, BodyHandlers.ofString());
}

void chat(HttpClient client, int port, String sessionId, String message) throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/chat"))
            .timeout(Duration.ofSeconds(10))
            .header("X-Session-Id", sessionId)
            .POST(BodyPublishers.ofString(message))
            .build();
    var response = client.send(request, BodyHandlers.ofString());
    if (response.statusCode() != 200 || !"reply".equals(response.body()))
        throw new AssertionError("R5.3 — expected the agent's answer from /chat but got %d: %s"
                .formatted(response.statusCode(), response.body()));
}

JSONObject requestWithLastMessage(String text) {
    return this.llmRequests.stream()
            .filter(request -> lastMessage(request).contains(text))
            .findFirst()
            .orElseThrow(() -> new AssertionError("R5.3 — no LLM request ends with: " + text));
}

static String lastMessage(JSONObject request) {
    var messages = request.getJSONArray("messages");
    return messages.getJSONObject(messages.length() - 1).toString();
}

static String messageContents(JSONObject request) {
    return request.getJSONArray("messages").toString();
}
