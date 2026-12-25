import java.nio.file.Files;
import java.util.List;

import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.improvements.boundary.ImprovementLog;
import airhacks.zsmith.improvements.control.ReportImprovementTool;
import airhacks.zsmith.skills.boundary.SkillStore;
import airhacks.zsmith.skills.control.LoadSkillTool;
import airhacks.zsmith.tools.boundary.Tool;
import airhacks.zsmith.tools.control.CalculatorTool;
import airhacks.zsmith.tools.control.ExecuteScriptTool;
import airhacks.zsmith.tools.control.FetchUrlTool;
import airhacks.zsmith.tools.control.LaunchAppTool;
import airhacks.zsmith.tools.control.ReadClipboardTool;
import airhacks.zsmith.tools.control.ReadFileTool;
import airhacks.zsmith.tools.control.WriteClipboardTool;
import airhacks.zsmith.tools.entity.ToolResult;

/// Traces tools spec R2.5 — see src/main/java/airhacks/zsmith/tools/package-info.java

record Case(String description, Tool tool, JSONObject input) {}

// R2.5 — If a handler reports a failure as text, then the BC shall open that text with `Error:`.
void main() throws Exception {
    // without a display both clipboard tools fail, and no test touches the user's clipboard
    System.setProperty("java.awt.headless", "true");
    var folder = Files.createTempDirectory("zunit-error-text");
    var failing = Files.writeString(folder.resolve("fail.sh"), "#!/bin/sh\necho partial\nexit 3\n");
    failing.toFile().setExecutable(true);

    var cases = List.of(
            new Case("a missing file", ReadFileTool.of(folder.toString()), input("path", "missing.txt")),
            new Case("a failing script", ExecuteScriptTool.create(), input("path", failing.toString())),
            new Case("a failing command", LaunchAppTool.create("fail", "fails", failing.toString()), new JSONObject()),
            new Case("an unusable URL", FetchUrlTool.create(), input("url", "no-scheme")),
            new Case("a division by zero", CalculatorTool.create(),
                    input("operation", "divide").put("a", 1).put("b", 0)),
            new Case("an unreadable clipboard", ReadClipboardTool.create(), new JSONObject()),
            new Case("an unwritable clipboard", WriteClipboardTool.create(), input("text", "text")),
            new Case("an unknown skill", new LoadSkillTool(new SkillStore(List.of(folder))), input("name", "ghost")),
            new Case("a refused improvement", new ReportImprovementTool(new ImprovementLog(folder.resolve("backlog"))),
                    new JSONObject()));

    for (var c : cases) {
        var answer = c.tool().execute(c.input());
        assert ToolResult.reportsError(answer)
                : "R2.5 — %s must open with `Error:` but got: %s".formatted(c.description(), answer);
    }

    assert !ToolResult.reportsError("3 files, first Error: none") : "R2.5 — only the opening of a text reports a failure";
    assert !ToolResult.reportsError(null) : "R2.5 — a tool that returned nothing reported nothing";
}

static JSONObject input(String name, String value) {
    return new JSONObject().put(name, value);
}
