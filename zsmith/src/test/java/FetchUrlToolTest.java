import java.net.InetSocketAddress;
import java.util.Objects;

import com.sun.net.httpserver.HttpServer;

import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.tools.boundary.Tools;
import airhacks.zsmith.tools.control.FetchUrlTool;

/// Traces tools spec R2.1, R2.3, R12.1 to R12.5 — see src/main/java/airhacks/zsmith/tools/package-info.java

void main() throws Exception {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    describesItself();
    truncatesTheServedBody();
    namesAnUnresolvedHost();
}

void truncatesTheServedBody() throws Exception {
    var body = "x".repeat(FetchUrlTool.MAX_BODY_LENGTH + 500);
    var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/", exchange -> {
        var bytes = body.getBytes();
        exchange.getResponseHeaders().add("Content-Type", "text/plain");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    });
    server.start();
    var url = "http://localhost:" + server.getAddress().getPort() + "/";
    var tool = FetchUrlTool.create();
    try {
        // R12.1 — When a URL is supplied, the BC shall return its status, content type and body.
        // R12.2 — The BC shall truncate a body exceeding the reportable length.
        var whole = tool.execute(new JSONObject().put("url", url));
        assert whole.startsWith("Status: 200\n") : "R12.1 — expected the status but got: " + whole.substring(0, 40);
        assert whole.contains("Content-Type: text/plain") : "R12.1 — expected the content type";
        assert whole.contains("Body-Length: 20500 (truncated to 20000)") : "R12.2 — expected truncation to the maximum";
        assert served(whole) == FetchUrlTool.MAX_BODY_LENGTH : "R12.2 — got " + served(whole) + " chars";

        // R12.4 — a call naming a shorter reportable length is truncated to it
        var sliced = tool.execute(new JSONObject().put("url", url).put("limit", 100));
        assert sliced.contains("(truncated to 100)") : "R12.4 — expected truncation to the requested length";
        assert served(sliced) == 100 : "R12.4 — got " + served(sliced) + " chars";

        var beyond = tool.execute(new JSONObject().put("url", url).put("limit", 90_000));
        assert served(beyond) == FetchUrlTool.MAX_BODY_LENGTH : "R12.4 — a call never exceeds the maximum";

        // R12.4 — the configuration names the default, the call's length takes precedence
        System.setProperty(FetchUrlTool.BODY_LIMIT_KEY, "300");
        ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
        try {
            assert served(tool.execute(new JSONObject().put("url", url))) == 300 : "R12.4 — configured default not applied";
            assert served(tool.execute(new JSONObject().put("url", url).put("limit", 700))) == 700 : "R12.4 — the call takes precedence";
        } finally {
            System.clearProperty(FetchUrlTool.BODY_LIMIT_KEY);
            ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
        }
    } finally {
        server.stop(0);
    }
}

int served(String result) {
    return result.substring(result.indexOf("Body:\n") + "Body:\n".length()).length();
}

void namesAnUnresolvedHost() {
    // R12.5 — If the host of the URL does not resolve, then the BC shall name the host as not found.
    // .invalid never resolves (RFC 2606), with or without a network
    var result = FetchUrlTool.create().execute(new JSONObject().put("url", "http://zsmith-absent.invalid/"));
    assert "Error: Host not found: zsmith-absent.invalid".equals(result) : "R12.5 — got: " + result;
}

void describesItself() {
    var tool = FetchUrlTool.create();

    // R2.1 — The BC shall publish each handler's name, description and input schema.
    assert "fetch_url".equals(tool.toolName()) : "R2.1 — expected 'fetch_url' but got: " + tool.toolName();

    // description is non-empty
    Objects.requireNonNull(tool.description(), "description should not be null");
    assert !tool.description().isBlank() : "description should be non-empty";

    // input schema contains url and required
    var schema = tool.inputSchema().toString();
    assert schema.contains("\"url\"") : "inputSchema should contain '\"url\"'";
    assert schema.contains("\"required\"") : "inputSchema should contain '\"required\"'";

    // missing url returns error
    var missingResult = tool.execute(new JSONObject());
    assert "Error: Missing required parameter: url".equals(missingResult) : "expected error for missing url but got: " + missingResult;

    // R12.3 — If the URL is unreachable, then the BC shall report the failure rather than fail.
    var noScheme = tool.execute(new JSONObject().put("url", "missing-scheme"));
    assert "Error: Invalid URL".equals(noScheme) : "R12.3 — expected 'Error: Invalid URL' but got: " + noScheme;

    // R2.3 — The BC shall report whether a handler may run concurrently with others.
    assert tool.parallel() : "R2.3 — fetch_url should be parallel-safe";

    // can be registered via withTool() and via Tools enum
    var direct = new Agent().withSystemPrompt("hi").withTool(FetchUrlTool.create());
    assert direct.tools().containsKey("fetch_url") : "agent should contain 'fetch_url' tool";

    var enumAgent = new Agent().withSystemPrompt("hi").withTools(Tools.FETCH_URL);
    assert enumAgent.tools().containsKey("fetch_url") : "agent should contain 'fetch_url' via enum";
}
