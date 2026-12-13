import static airhacks.zsmith.http.Requirement.Rn.*;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import airhacks.zsmith.http.Requirement;
import airhacks.zsmith.http.boundary.AgentHttpServer;
import airhacks.zsmith.http.control.ConsoleFiles;

/// Traces http spec R5.1, R5.2, R5.3, R5.4, R5.5, R5.6, R5.7 — see src/main/java/airhacks/zsmith/http/package-info.java
/// The console is a folder written for the test and put on a classpath of its own: a page,
/// a script in a sub folder, a style sheet, the spec file — and a secret beside the folder.

static final String PAGE = "<!doctype html><title>console</title>";

/// One request against a server, the status it has to answer, and — where the file is
/// delivered — its content and the start of its content type.
record Delivery(Requirement.Rn req, String description, AgentHttpServer server, String method, String path,
        int status, String content, String contentType) {}

void main() throws Exception {
    var classpath = Files.createTempDirectory("zunit-console");
    var console = Files.createDirectories(classpath.resolve(ConsoleFiles.FOLDER));
    Files.writeString(console.resolve("index.html"), PAGE);
    Files.writeString(console.resolve("console.css"), "body { margin: 0 }");
    Files.writeString(console.resolve("package-info.md"), "# Console");
    Files.createDirectories(console.resolve("boundary"));
    Files.writeString(console.resolve("boundary/Console.js"), "export const console = 1;");
    Files.writeString(console.resolve("boundary/package-info.md"), "# nested");
    Files.writeString(console.getParent().resolve("secret.txt"), "secret");

    try (var loader = new URLClassLoader(new URL[] { classpath.toUri().toURL() }, null);
            var client = HttpClient.newHttpClient()) {
        var on = AgentHttpServer.start((sessionId, message) -> "echo:" + message, 0,
                new ConsoleFiles(loader, ConsoleFiles.FOLDER));
        var off = AgentHttpServer.start((sessionId, message) -> "echo:" + message, 0);
        try {
            var deliveries = List.of(
                    new Delivery(R5_1, "the root address", on, "GET", "/", 200, PAGE, "text/html"),
                    new Delivery(R5_2, "the page by its name", on, "GET", "/index.html", 200, PAGE, "text/html"),
                    new Delivery(R5_2, "a script in a sub folder", on, "GET", "/boundary/Console.js", 200,
                            "export const console = 1;", "text/javascript"),
                    new Delivery(R5_2, "a style sheet", on, "GET", "/console.css", 200, "body { margin: 0 }", "text/css"),
                    new Delivery(R5_3, "the root address, console off", off, "GET", "/", 404, null, null),
                    new Delivery(R5_3, "the page, console off", off, "GET", "/index.html", 404, null, null),
                    new Delivery(R5_3, "a script, console off", off, "GET", "/boundary/Console.js", 404, null, null),
                    new Delivery(R5_4, "a step up to the secret", on, "GET", "/../secret.txt", 404, null, null),
                    new Delivery(R5_4, "an encoded step up", on, "GET", "/%2e%2e/secret.txt", 404, null, null),
                    new Delivery(R5_4, "a step up from a sub folder", on, "GET", "/boundary/../../secret.txt", 404, null, null),
                    new Delivery(R5_4, "an encoded separator", on, "GET", "/..%2Fsecret.txt", 404, null, null),
                    new Delivery(R5_5, "the spec file", on, "GET", "/package-info.md", 404, null, null),
                    new Delivery(R5_5, "a spec file in a sub folder", on, "GET", "/boundary/package-info.md", 404, null, null),
                    new Delivery(R5_6, "a file that does not exist", on, "GET", "/missing.js", 404, null, null),
                    new Delivery(R5_6, "a folder", on, "GET", "/boundary", 404, null, null),
                    new Delivery(R5_6, "a folder with a slash", on, "GET", "/boundary/", 404, null, null),
                    new Delivery(R5_7, "a submitted text to the page", on, "POST", "/", 405, "GET", null),
                    new Delivery(R5_7, "a removal of a script", on, "DELETE", "/boundary/Console.js", 405, "GET", null));
            for (var c : deliveries) {
                var response = send(client, c.server(), c.method(), c.path());
                var type = response.headers().firstValue("Content-Type").orElse("");
                assert response.statusCode() == c.status()
                        && (c.content() == null ? !response.body().contains("secret") : response.body().contains(c.content()))
                        && (c.contentType() == null || type.startsWith(c.contentType()))
                        : "%s — %s — %s: expected %d with [%s] as %s but got %d with [%s] as %s"
                                .formatted(c.req(), c.req().statement(), c.description(), c.status(), c.content(),
                                        c.contentType(), response.statusCode(), response.body(), type);
            }

            var chat = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:%d/chat".formatted(on.port())))
                    .POST(BodyPublishers.ofString("hello")).build(), BodyHandlers.ofString());
            assert "echo:hello".equals(chat.body())
                    : "%s — %s — chat beside the console: expected the conversation's answer but got %s"
                            .formatted(R5_1, R5_1.statement(), chat.body());
        } finally {
            on.stop();
            off.stop();
        }
    } finally {
        try (var files = Files.walk(classpath)) {
            files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }
}

/// The path goes out as written: the client would otherwise resolve a step up before it sends.
static HttpResponse<String> send(HttpClient client, AgentHttpServer server, String method, String path)
        throws Exception {
    try (var socket = new Socket("127.0.0.1", server.port())) {
        socket.setSoTimeout(5_000);
        var request = "%s %s HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".formatted(method, path);
        socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
        socket.getOutputStream().flush();
        var raw = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return Raw.of(raw);
    }
}

/// The answer read off the socket, as much of an `HttpResponse` as the assertions use.
record Raw(int statusCode, java.net.http.HttpHeaders headers, String body) implements HttpResponse<String> {

    static Raw of(String raw) {
        var split = raw.indexOf("\r\n\r\n");
        var head = raw.substring(0, split).split("\r\n");
        var headers = new HashMap<String, List<String>>();
        for (var i = 1; i < head.length; i++) {
            var colon = head[i].indexOf(':');
            headers.put(head[i].substring(0, colon).trim(), List.of(head[i].substring(colon + 1).trim()));
        }
        return new Raw(Integer.parseInt(head[0].split(" ")[1]),
                java.net.http.HttpHeaders.of(headers, (name, value) -> true), raw.substring(split + 4));
    }

    @Override public HttpRequest request() { return null; }
    @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
    @Override public Optional<javax.net.ssl.SSLSession> sslSession() { return Optional.empty(); }
    @Override public URI uri() { return null; }
    @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
}
