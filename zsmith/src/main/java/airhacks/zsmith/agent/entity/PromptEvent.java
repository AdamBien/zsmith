package airhacks.zsmith.agent.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Enabled;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

/// Off by default and an event of its own, because a recording switches whole events on and not
/// single fields.
@Concern(OBSERVABILITY)
@Name(PromptEvent.NAME)
@Label("Prompt")
@Category({"zsmith", "agent"})
@Description("The prompts one chat loop started with. Off by default: whoever records it records content")
@Enabled(false)
public class PromptEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.agent.Prompt";

    @Label("Agent Name")
    public String agentName;

    @Label("Run Id")
    @Description("The chat loop these prompts started")
    public String runId;

    @Label("System Prompt")
    @Description("As sent to the model, with the skills and memories added to it")
    public String systemPrompt;

    @Label("User Message")
    @Description("The message that started the chat loop, for a sub-agent the task it was given")
    public String userMessage;

    public static void record(String agentName, String runId, String systemPrompt, String userMessage) {
        var event = new PromptEvent();
        if (!event.shouldCommit()) {
            return;
        }
        event.agentName = agentName;
        event.runId = runId;
        event.systemPrompt = systemPrompt;
        event.userMessage = userMessage;
        event.commit();
    }
}
