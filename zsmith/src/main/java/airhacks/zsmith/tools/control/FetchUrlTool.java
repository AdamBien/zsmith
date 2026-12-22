package airhacks.zsmith.tools.control;

import airhacks.zsmith.tools.boundary.Tool;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.configuration.control.HttpTimeouts;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.Concern;
import static airhacks.zsmith.Concern.Kind.EXTERNAL_SYSTEM;

@Concern(EXTERNAL_SYSTEM)
public interface FetchUrlTool {

    /// Deliberately shorter than the LLM transport timeouts: a page fetch should fail fast
    /// rather than block a tool turn. Overridable as ISO-8601 durations via `fetch.connect.timeout`
    /// and `fetch.request.timeout`. The errors — including timeouts — are returned as the tool
    /// result string, not thrown, so the model can react to them.
    Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(15);
    /// A fetched body stays in the conversation and is sent again with every later turn, so the
    /// reportable length is what a fetch costs. `fetch.body.limit` lowers it for an agent that
    /// reads facts off the top of a page; `limit` sets it for a single call. Neither exceeds
    /// MAX_BODY_LENGTH.
    int MAX_BODY_LENGTH = 20_000;
    String BODY_LIMIT_KEY = "fetch.body.limit";
    String USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    static Duration connectTimeout() {
        return HttpTimeouts.duration("fetch.connect.timeout", DEFAULT_CONNECT_TIMEOUT);
    }

    static Duration requestTimeout() {
        return HttpTimeouts.duration("fetch.request.timeout", DEFAULT_REQUEST_TIMEOUT);
    }

    /// Built lazily so the configured connect timeout is read on first fetch, after config is
    /// loaded — never at interface initialization (which `create()` would trigger too early).
    static HttpClient client() {
        return Holder.instance();
    }

    final class Holder {
        private static volatile HttpClient instance;

        static HttpClient instance() {
            var current = instance;
            if (current != null) {
                return current;
            }
            synchronized (Holder.class) {
                if (instance == null) {
                    instance = HttpClient.newBuilder()
                            .connectTimeout(connectTimeout())
                            .followRedirects(Redirect.NORMAL)
                            .build();
                }
                return instance;
            }
        }
    }

    enum Field { url, limit }

    static int bodyLimit(JSONObject input) {
        var requested = input.has(Field.limit.name())
                ? input.optInt(Field.limit.name(), MAX_BODY_LENGTH)
                : ZCfg.integer(BODY_LIMIT_KEY, MAX_BODY_LENGTH);
        return Math.clamp(requested, 1, MAX_BODY_LENGTH);
    }

    static Tool create() {
        return Tool.of(
                "fetch_url",
                "Fetches the content of a URL using a browser User-Agent and returns status, content type, and up to 20000 chars of the body. Use this to retrieve page or API content; use check_link only for lightweight reachability verification. The body stays in the conversation: pass limit when the start of the body answers the question.",
                Tool.schema(
                        Tool.Prop.string(Field.url, "The URL to fetch"),
                        Tool.Prop.integer(Field.limit, "The most chars of the body to return, at most 20000").optional()),
                FetchUrlTool::run,
                true);
    }

    private static String run(JSONObject input) {
        if (!input.has(Field.url.name()) || input.getString(Field.url.name()).isBlank()) {
            return "Error: Missing required parameter: url";
        }

        var urlString = input.getString(Field.url.name());

        URI uri;
        try {
            uri = URI.create(urlString);
            if (uri.getScheme() == null) {
                return "Error: Invalid URL";
            }
        } catch (IllegalArgumentException e) {
            return "Error: Invalid URL";
        }

        try {
            var request = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(requestTimeout())
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "*/*")
                    .GET()
                    .build();

            var response = client().send(request, HttpResponse.BodyHandlers.ofString());

            var statusCode = response.statusCode();
            var contentType = response.headers()
                    .firstValue("Content-Type")
                    .orElse("unknown");
            var finalUri = response.uri();
            var body = response.body();
            var limit = bodyLimit(input);
            var truncated = body.length() > limit;
            var bodyOut = truncated ? body.substring(0, limit) : body;

            return "Status: %d\nFinal-URL: %s\nContent-Type: %s\nBody-Length: %d%s\nBody:\n%s"
                    .formatted(statusCode, finalUri, contentType, body.length(),
                            truncated ? " (truncated to " + limit + ")" : "",
                            bodyOut);

        } catch (HttpTimeoutException e) {
            return "Error: Connection timed out";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Unreachable.describe(e, uri);
        } catch (Exception e) {
            return Unreachable.describe(e, uri);
        }
    }
}
