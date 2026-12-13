package airhacks.zsmith.http.control;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import airhacks.zsmith.logging.control.Log;

/// Delivers the files of the console from the classpath. The web application's folder —
/// its page, its shared modules and the `console` component — is the root of the address
/// space: the root address is the page, every other address a file beside it. Nothing
/// outside that folder is reachable, and neither is a spec file.
public record ConsoleFiles(ClassLoader loader, String folder) implements HttpHandler {

    public static final String FOLDER = "META-INF/resources";
    static final String PAGE = "index.html";
    static final String SPEC = "package-info.md";
    static final String FALLBACK_TYPE = "application/octet-stream";

    static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("html", "text/html; charset=utf-8"),
            Map.entry("js", "text/javascript; charset=utf-8"),
            Map.entry("mjs", "text/javascript; charset=utf-8"),
            Map.entry("css", "text/css; charset=utf-8"),
            Map.entry("json", "application/json; charset=utf-8"),
            Map.entry("webmanifest", "application/manifest+json; charset=utf-8"),
            Map.entry("txt", "text/plain; charset=utf-8"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("woff2", "font/woff2"));

    /// The console that ships in the jar.
    public static ConsoleFiles bundled() {
        return new ConsoleFiles(ConsoleFiles.class.getClassLoader(), FOLDER);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var method = exchange.getRequestMethod();
            var head = "HEAD".equalsIgnoreCase(method);
            if (!head && !"GET".equalsIgnoreCase(method)) {
                Exchanges.sendPlain(exchange, 405, "Method not allowed — use GET");
                return;
            }
            var file = file(exchange.getRequestURI().getPath());
            if (file.isEmpty()) {
                Exchanges.sendPlain(exchange, 404, "Not found");
                return;
            }
            byte[] content;
            try (var in = file.get().openStream()) {
                content = in.readAllBytes();
            }
            exchange.getResponseHeaders().add("Content-Type", contentType(file.get().getPath()));
            exchange.getResponseHeaders().add("Cache-Control", "no-cache");
            if (head) {
                exchange.getResponseHeaders().add("Content-Length", String.valueOf(content.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, content.length == 0 ? -1 : content.length);
            if (content.length > 0) {
                try (var out = exchange.getResponseBody()) {
                    out.write(content);
                }
            }
        } catch (Exception e) {
            Log.error("console delivery error: " + e.getMessage(), e);
        }
    }

    /// The console file a request path names — empty for a path that leaves the folder,
    /// names the spec file, a folder, or nothing that exists.
    Optional<URL> file(String requestPath) {
        if (requestPath == null || !requestPath.startsWith("/")) {
            return Optional.empty();
        }
        var relative = "/".equals(requestPath) ? PAGE : requestPath.substring(1);
        if (!confined(relative) || relative.equals(SPEC) || relative.endsWith("/" + SPEC)) {
            return Optional.empty();
        }
        var resource = this.loader.getResource(this.folder + "/" + relative);
        return Optional.ofNullable(resource).filter(ConsoleFiles::regularFile);
    }

    /// Every segment has to be a plain name: no empty one, no step up, nothing a file
    /// system could read as a separator or a drive.
    static boolean confined(String relative) {
        if (relative.isEmpty() || relative.endsWith("/") || relative.contains("\\") || relative.contains(":")) {
            return false;
        }
        for (var segment : relative.split("/")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return false;
            }
        }
        return true;
    }

    /// A classpath on the file system also answers folders; only a regular file is delivered.
    static boolean regularFile(URL resource) {
        if (!"file".equals(resource.getProtocol())) {
            return !resource.getPath().endsWith("/");
        }
        try {
            return Files.isRegularFile(Path.of(resource.toURI()));
        } catch (URISyntaxException | IllegalArgumentException e) {
            return false;
        }
    }

    static String contentType(String path) {
        var name = path.substring(path.lastIndexOf('/') + 1);
        var dot = name.lastIndexOf('.');
        var extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
        return CONTENT_TYPES.getOrDefault(extension, FALLBACK_TYPE);
    }
}
