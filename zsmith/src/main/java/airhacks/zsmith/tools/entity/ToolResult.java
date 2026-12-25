package airhacks.zsmith.tools.entity;

import airhacks.zsmith.json.JSONObject;

public record ToolResult(String toolUseId, String content, boolean isError) {

    /// The prefix a tool opens a failure with that it reports as text rather than by throwing.
    static final String ERROR_PREFIX = "Error:";

    /// Whether a tool that returned normally says that it failed. The text is all there is to go
    /// by, so a result that merely quotes one, a log file opening with `Error:`, reads as one too.
    public static boolean reportsError(String content) {
        return content != null && content.startsWith(ERROR_PREFIX);
    }

    public static ToolResult success(String toolUseId, String content) {
        return new ToolResult(toolUseId, content, false);
    }

    public static ToolResult error(String toolUseId, String errorMessage) {
        return new ToolResult(toolUseId, errorMessage, true);
    }

    public JSONObject toContentBlock() {
        var block = new JSONObject()
                .put("type", "tool_result")
                .put("tool_use_id", this.toolUseId)
                .put("content", this.content);
        if (this.isError) {
            block.put("is_error", true);
        }
        return block;
    }
}
