import static airhacks.zsmith.http.Requirement.Rn.*;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;

import airhacks.zsmith.http.boundary.AgentHttpServer;

/// Traces http spec R1.1, R1.2, R1.3, R1.4 — see src/main/java/airhacks/zsmith/http/package-info.java

void main() throws Exception {
    try (var client = HttpClient.newHttpClient()) {
        int free;
        try (var socket = new ServerSocket(0)) {
            free = socket.getLocalPort();
        }
        var server = AgentHttpServer.start((sessionId, message) -> "echo:" + message, free);
        try {
            var addresses = NetworkInterface.networkInterfaces()
                    .filter(network -> up(network))
                    .flatMap(NetworkInterface::inetAddresses)
                    .filter(Inet4Address.class::isInstance)
                    .map(InetAddress::getHostAddress)
                    .toList();
            assert !addresses.isEmpty() : "%s — %s: found no network interface to call".formatted(R1_1, R1_1.statement());
            for (var address : addresses) {
                var answer = chat(client, address, free);
                assert "echo:hello".equals(answer) : "%s — %s — interface %s, port %d: expected an answer but got %s"
                        .formatted(R1_1, R1_1.statement(), address, free, answer);
            }

            assert server.port() == free : "%s — %s: expected port %d but got %d"
                    .formatted(R1_2, R1_2.statement(), free, server.port());
            var picked = AgentHttpServer.start((sessionId, message) -> "picked", 0);
            try {
                assert picked.port() > 0 && "picked".equals(chat(client, "127.0.0.1", picked.port()))
                        : "%s — %s — a port the server picks: expected the listening port but got %d"
                                .formatted(R1_2, R1_2.statement(), picked.port());
            } finally {
                picked.stop();
            }

            try {
                var second = AgentHttpServer.start((sessionId, message) -> "", free);
                second.stop();
                throw new AssertionError("%s — %s: expected the start on the taken port %d to fail"
                        .formatted(R1_3, R1_3.statement(), free));
            } catch (IllegalStateException expected) {
                assert expected.getMessage().contains(String.valueOf(free))
                        : "%s — %s: expected the port %d named but got [%s]"
                                .formatted(R1_3, R1_3.statement(), free, expected.getMessage());
            }
        } finally {
            server.stop();
        }

        try {
            var answer = chat(client, "127.0.0.1", free);
            throw new AssertionError("%s — %s: expected no call accepted after the stop but got %s"
                    .formatted(R1_4, R1_4.statement(), answer));
        } catch (IOException expected) {
            // refused: nothing listens any more
        }
    }
}

static boolean up(NetworkInterface network) {
    try {
        return network.isUp();
    } catch (SocketException e) {
        return false;
    }
}

static String chat(HttpClient client, String address, int port) throws IOException, InterruptedException {
    var request = HttpRequest.newBuilder(URI.create("http://%s:%d/chat".formatted(address, port)))
            .timeout(Duration.ofSeconds(5))
            .POST(BodyPublishers.ofString("hello"))
            .build();
    return client.send(request, BodyHandlers.ofString()).body();
}
