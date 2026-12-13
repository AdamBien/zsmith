import static airhacks.zsmith.http.Requirement.Rn.*;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import airhacks.zsmith.http.Requirement;
import airhacks.zsmith.http.boundary.AgentHttpServer;
import airhacks.zsmith.http.boundary.ChatEngine;

/// Traces http spec R2.1, R2.2, R2.3, R2.4, R2.5, R3.1, R3.2, R3.3, R3.4
/// — see src/main/java/airhacks/zsmith/http/package-info.java
/// The conversation echoes its message, answers nothing to "silence" and fails on "boom".

/// One call: its operation, how it is made, what it submits — null for nothing — and
/// the status and text the answer has to carry. A null `reached` means the conversation
/// must not be reached; otherwise it is the message the conversation has to receive.
record Call(Requirement.Rn req, String description, String operation, String method, String body,
        int status, String answer, String reached) {}

void main() throws Exception {
    var received = new CopyOnWriteArrayList<String>();
    ChatEngine engine = (sessionId, message) -> {
        received.add(message);
        return switch (message) {
            case "silence" -> null;
            case "boom" -> throw new IllegalStateException("the model is overloaded");
            default -> "echo:" + message;
        };
    };
    var calls = List.of(
            new Call(R2_1, "a submitted message", "/chat", "POST", "hello", 200, "echo:hello", "hello"),
            new Call(R2_2, "an empty message", "/chat", "POST", "", 400, "empty", null),
            new Call(R2_3, "a read instead of a submitted text", "/chat", "GET", null, 405, "POST", null),
            new Call(R2_3, "a removal instead of a submitted text", "/chat", "DELETE", null, 405, "POST", null),
            new Call(R2_4, "a conversation that fails", "/chat", "POST", "boom", 500, "the model is overloaded", "boom"),
            new Call(R2_5, "a conversation that answers nothing", "/chat", "POST", "silence", 200, "", "silence"),
            new Call(R3_1, "a seed", "/act", "POST", "tidy up", 200, "echo:tidy up", "tidy up"),
            new Call(R3_2, "no seed", "/act", "POST", "", 200, "echo:go", "go"),
            new Call(R3_3, "a read instead of a submitted text", "/act", "GET", null, 405, "POST", null),
            new Call(R3_4, "a conversation that fails", "/act", "POST", "boom", 500, "the model is overloaded", "boom"));

    var server = AgentHttpServer.start(engine, 0);
    try (var client = HttpClient.newHttpClient()) {
        for (var c : calls) {
            received.clear();
            var publisher = c.body() == null ? BodyPublishers.noBody() : BodyPublishers.ofString(c.body());
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:%d%s".formatted(server.port(), c.operation())))
                    .timeout(Duration.ofSeconds(5))
                    .method(c.method(), publisher)
                    .build();
            HttpResponse<String> response = client.send(request, BodyHandlers.ofString());
            var answered = c.answer().isEmpty() ? response.body().isEmpty() : response.body().contains(c.answer());
            var reached = c.reached() == null ? received.isEmpty() : List.of(c.reached()).equals(received);
            assert response.statusCode() == c.status() && answered && reached
                    : "%s — %s — %s: expected %d with [%s] and the conversation given %s but got %d with [%s] and %s"
                            .formatted(c.req(), c.req().statement(), c.description(), c.status(), c.answer(),
                                    c.reached(), response.statusCode(), response.body(), received);
        }
    } finally {
        server.stop();
    }
}
