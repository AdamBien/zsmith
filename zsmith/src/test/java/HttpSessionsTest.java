import static airhacks.zsmith.http.Requirement.Rn.*;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import airhacks.zsmith.http.boundary.AgentHttpServer;
import airhacks.zsmith.http.boundary.ChatEngine;
import airhacks.zsmith.http.control.Sessions;

/// Traces http spec R4.1, R4.2, R4.3, R4.4, R4.5 — see src/main/java/airhacks/zsmith/http/package-info.java

static final String HEADER = "X-Session-Id";

void main() throws Exception {
    try (var client = HttpClient.newHttpClient()) {
        keepsTheSessionOfACall(client);
        holdsTheNextCallOfASession(client);
        runsSessionsAtTheSameTime(client);
    }
}

void keepsTheSessionOfACall(HttpClient client) throws Exception {
    var sessions = new CopyOnWriteArrayList<String>();
    var server = AgentHttpServer.start((sessionId, message) -> {
        sessions.add(sessionId);
        return message;
    }, 0);
    try {
        for (var operation : List.of("/chat", "/act")) {
            sessions.clear();
            var named = call(client, server, operation, "alice", "hello");
            assert List.of("alice").equals(sessions)
                    : "%s — %s — %s: expected the call in the conversation of alice but it ran in %s"
                            .formatted(R4_1, R4_1.statement(), operation, sessions);
            assert "alice".equals(session(named))
                    : "%s — %s — %s with a session id: expected alice answered but got %s"
                            .formatted(R4_3, R4_3.statement(), operation, session(named));

            sessions.clear();
            var first = call(client, server, operation, null, "hello");
            var second = call(client, server, operation, null, "hello");
            assert sessions.size() == 2 && !sessions.get(0).isBlank() && !sessions.get(0).equals(sessions.get(1))
                    : "%s — %s — %s without a session id: expected two fresh session ids but got %s"
                            .formatted(R4_2, R4_2.statement(), operation, sessions);
            assert sessions.get(0).equals(session(first)) && sessions.get(1).equals(session(second))
                    : "%s — %s — %s without a session id: expected the fresh ids %s answered but got %s and %s"
                            .formatted(R4_3, R4_3.statement(), operation, sessions, session(first), session(second));
        }
        var blank = new Sessions().resolveOrCreate("  ");
        assert !blank.isBlank() : "%s — %s — a blank session id: expected a fresh one but got [%s]"
                .formatted(R4_2, R4_2.statement(), blank);
    } finally {
        server.stop();
    }
}

void holdsTheNextCallOfASession(HttpClient client) throws Exception {
    var running = new AtomicInteger();
    var most = new AtomicInteger();
    var server = AgentHttpServer.start(slow(running, most), 0);
    try {
        var calls = List.of(
                async(client, server, "/chat", "alice"), async(client, server, "/act", "alice"),
                async(client, server, "/chat", "alice"));
        for (var call : calls) {
            assert call.get(10, TimeUnit.SECONDS).statusCode() == 200
                    : "%s — %s: expected every call of the session answered".formatted(R4_4, R4_4.statement());
        }
        assert most.get() == 1 : "%s — %s: expected one call of the session at a time but %d ran together"
                .formatted(R4_4, R4_4.statement(), most.get());
    } finally {
        server.stop();
    }
}

void runsSessionsAtTheSameTime(HttpClient client) throws Exception {
    var together = new CountDownLatch(2);
    ChatEngine meeting = (sessionId, message) -> {
        together.countDown();
        try {
            return together.await(5, TimeUnit.SECONDS) ? "met" : "alone";
        } catch (InterruptedException e) {
            return "interrupted";
        }
    };
    var server = AgentHttpServer.start(meeting, 0);
    try {
        var alice = async(client, server, "/chat", "alice");
        var bob = async(client, server, "/chat", "bob");
        var answers = List.of(alice.get(10, TimeUnit.SECONDS).body(), bob.get(10, TimeUnit.SECONDS).body());
        assert List.of("met", "met").equals(answers)
                : "%s — %s: expected the calls of alice and bob to run together but got %s"
                        .formatted(R4_5, R4_5.statement(), answers);
    } finally {
        server.stop();
    }
}

/// A conversation that takes 200 ms and notes how many calls run in it together.
static ChatEngine slow(AtomicInteger running, AtomicInteger most) {
    return (sessionId, message) -> {
        most.accumulateAndGet(running.incrementAndGet(), Math::max);
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            running.decrementAndGet();
        }
        return message;
    };
}

static String session(HttpResponse<String> response) {
    return response.headers().firstValue(HEADER).orElse(null);
}

static HttpRequest request(AgentHttpServer server, String operation, String sessionId, String body) {
    var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:%d%s".formatted(server.port(), operation)))
            .timeout(Duration.ofSeconds(10))
            .POST(BodyPublishers.ofString(body));
    if (sessionId != null) {
        builder.header(HEADER, sessionId);
    }
    return builder.build();
}

static HttpResponse<String> call(HttpClient client, AgentHttpServer server, String operation, String sessionId,
        String body) throws IOException, InterruptedException {
    return client.send(request(server, operation, sessionId, body), BodyHandlers.ofString());
}

static CompletableFuture<HttpResponse<String>> async(HttpClient client, AgentHttpServer server, String operation,
        String sessionId) {
    return client.sendAsync(request(server, operation, sessionId, "hello"), BodyHandlers.ofString());
}
