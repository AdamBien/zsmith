import java.util.Objects;

import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.tools.control.LinkCheckerTool;

/// Traces tools spec R13.2, R13.3 — see src/main/java/airhacks/zsmith/tools/package-info.java
/// (R13.1 needs a reachable URL and is not yet traced.)

void main() {
    var tool = LinkCheckerTool.create();

    // tool name is "check_link"
    assert "check_link".equals(tool.toolName()) : "expected 'check_link' but got: " + tool.toolName();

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

    // R13.2 — If the URL is unreachable, then the BC shall report it as unreachable.
    var malformedResult = tool.execute(new JSONObject().put("url", "not a valid url"));
    assert malformedResult.startsWith("Error:") : "R13.2 — expected error for malformed url but got: " + malformedResult;

    var noScheme = tool.execute(new JSONObject().put("url", "missing-scheme"));
    assert "Error: Invalid URL".equals(noScheme) : "R13.2 — expected 'Error: Invalid URL' but got: " + noScheme;

    // R13.3 — If the host of the URL does not resolve, then the BC shall name the host as not found.
    // .invalid never resolves (RFC 2606), with or without a network
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    var absent = tool.execute(new JSONObject().put("url", "https://zsmith-absent.invalid/"));
    assert "Error: Host not found: zsmith-absent.invalid".equals(absent) : "R13.3 — got: " + absent;
}
