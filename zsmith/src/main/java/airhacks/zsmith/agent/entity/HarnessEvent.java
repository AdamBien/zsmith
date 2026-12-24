package airhacks.zsmith.agent.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

@Concern(OBSERVABILITY)
@Name(HarnessEvent.NAME)
@Label("Harness")
@Category({"zsmith", "agent"})
@Description("What one chat loop ran on: version, model settings, and hashes of instructions, tools and skills")
public class HarnessEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.agent.Harness";

    @Label("Agent Name")
    public String agentName;

    @Label("Run Id")
    @Description("The chat loop that ran on this harness")
    public String runId;

    @Label("Harness Id")
    @Description("Equal for runs on the same harness; the key its text is stored under with the transcripts")
    public String harnessId;

    @Label("Version")
    @Description("The zsmith version")
    public String version;

    @Label("Provider")
    public String provider;

    @Label("Parameters")
    @Description("The model settings of the request as JSON, without prompt, conversation and tools")
    public String parameters;

    @Label("Max Iterations")
    public int maxIterations;

    @Label("Instructions Hash")
    @Description("The system prompt without recalled memories")
    public String instructionsHash;

    @Label("Tools Hash")
    public String toolsHash;

    @Label("Skills Hash")
    @Description("The bodies of the skills the agent may load")
    public String skillsHash;

    /// Hashes rather than text, because a recording is handed around and the prompt is content.
    public static HarnessEvent of(String agentName, String runId, Harness harness) {
        var event = new HarnessEvent();
        event.agentName = agentName;
        event.runId = runId;
        event.harnessId = harness.id();
        event.version = harness.version();
        event.provider = harness.provider();
        event.parameters = harness.parameters();
        event.maxIterations = harness.maxIterations();
        event.instructionsHash = harness.instructionsHash();
        event.toolsHash = harness.toolsHash();
        event.skillsHash = harness.skillsHash();
        return event;
    }
}
