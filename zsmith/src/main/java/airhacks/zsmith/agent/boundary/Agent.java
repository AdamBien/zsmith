package airhacks.zsmith.agent.boundary;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import airhacks.zsmith.json.JSONArray;

import airhacks.zsmith.agent.control.ToolInvocations;
import airhacks.zsmith.agent.control.SubAgentTool;
import airhacks.zsmith.agent.control.Version;
import airhacks.zsmith.agent.entity.AgentDefaults;
import airhacks.zsmith.agent.entity.AgentTurnEvent;
import airhacks.zsmith.agent.entity.Answer;
import airhacks.zsmith.agent.entity.Harness;
import airhacks.zsmith.agent.entity.HarnessEvent;
import airhacks.zsmith.agent.entity.PromptEvent;
import airhacks.zsmith.agent.entity.RatingEvent;
import airhacks.zsmith.agent.entity.Run;
import airhacks.zsmith.llm.control.LLM;
import airhacks.zsmith.llm.entity.ToolChoice;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.correlation.control.Correlations;
import airhacks.zsmith.correlation.entity.Correlation;
import airhacks.zsmith.episodicmemory.boundary.EpisodicMemoryStore;
import airhacks.zsmith.episodicmemory.control.RecallMemoryTool;
import airhacks.zsmith.episodicmemory.control.SearchMemoryTool;
import airhacks.zsmith.episodicmemory.control.StoreMemoryTool;
import airhacks.zsmith.improvements.boundary.ImprovementLog;
import airhacks.zsmith.improvements.control.ReportImprovementTool;
import airhacks.zsmith.errors.control.Errors;
import airhacks.zsmith.agentcore.boundary.AgentCoreServer;
import airhacks.zsmith.http.boundary.AgentHttpServer;
import airhacks.zsmith.http.boundary.ChatEngine;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.logging.boundary.LogSink;
import airhacks.zsmith.logging.control.ProgressBar;
import airhacks.zsmith.telemetry.boundary.EventCapture;
import airhacks.zsmith.telemetry.boundary.RunTally;
import airhacks.zsmith.memory.entity.Memory;
import airhacks.zsmith.memory.entity.Message;
import airhacks.zsmith.skills.boundary.SkillStore;
import airhacks.zsmith.skills.control.LoadSkillTool;
import airhacks.zsmith.skills.entity.Skill;
import airhacks.zsmith.systemprompt.control.SystemPromptLoader;
import airhacks.zsmith.tools.boundary.SandboxTools;
import airhacks.zsmith.tools.boundary.SandboxedFileSystem;
import airhacks.zsmith.tools.boundary.ToolProfiles;
import airhacks.zsmith.tools.control.LaunchAppTool;
import airhacks.zsmith.tools.boundary.Tool;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;
import airhacks.zsmith.transcripts.entity.Rating;
import airhacks.zsmith.transcripts.entity.Transcript;

/// `instructions` is the system prompt without the memories recalled into it — the part a
/// developer authors, and so the part that says whether two runs were instructed alike.
/// `latestRun` holds the run started last, empty before the first. Like the memory it is shared by
/// every `with…` copy, so a run can be rated and a session continued through any of them.
public record Agent(String name, String systemPrompt, Memory memory, Map<String, Tool> tools, int maxIterations,
        float temperature, EpisodicMemoryStore episodicMemory, String instructions,
        AtomicReference<Run> latestRun) {

    public Agent {
        tools = new HashMap<>(tools);
    }

    public Agent(String name, String systemPrompt, Memory memory, Map<String, Tool> tools, int maxIterations,
            float temperature, EpisodicMemoryStore episodicMemory) {
        this(name, systemPrompt, memory, tools, maxIterations, temperature, episodicMemory, systemPrompt,
                new AtomicReference<>());
    }

    public static final String version = Version.current();

    static {
        Log.agent("zsmith v" + version);
        ZCfg.loadBaseConfig("zsmith");
    }

    public Agent(String name, String systemPrompt) {
        this(name, systemPrompt, AgentDefaults.fromConfig());
    }

    private Agent(String name, String systemPrompt, AgentDefaults defaults) {
        var agentName = name != null ? name : defaults.name();
        this(
                agentName,
                SystemPromptLoader.resolve(ZCfg.APP_NAME, agentName, systemPrompt, defaults.systemPrompt()),
                new Memory(),
                new HashMap<>(),
                defaults.maxIterations(),
                defaults.temperature(),
                null);
        ZCfg.loadNamedAgentConfig(this.name);
    }

    public Agent(String name) {
        this(name, null);
    }

    public Agent() {
        this(null, null);
    }

    public Agent withTool(Tool tool) {
        this.tools.put(tool.toolName(), tool);
        return this;
    }

    public Agent withTools(Tool... tools) {
        for (var tool : tools) {
            this.tools.put(tool.toolName(), tool);
        }
        return this;
    }

    public Agent withTools(List<? extends Tool> tools) {
        tools.forEach(this::withTool);
        return this;
    }

    public Agent withUserIOTools() {
        return withTools(ToolProfiles.userIO());
    }

    public Agent withFileIOTools() {
        return withTools(ToolProfiles.fileIO(this.name));
    }

    public Agent withSandbox(Path rootDirectory, SandboxTools... tools) {
        var sandbox = new SandboxedFileSystem(rootDirectory);
        var selected = tools.length == 0 ? SandboxTools.values() : tools;
        for (var tool : selected) {
            withTool(tool.create(sandbox));
        }
        return this;
    }

    public Agent withAllTools() {
        return withTools(ToolProfiles.all());
    }

    public Agent withLaunchAppTool(String toolName, String description, String command) {
        return withTool(LaunchAppTool.create(toolName, description, command));
    }

    public Agent withLaunchAppTool() {
        return withTool(LaunchAppTool.fromConfig());
    }

    public Agent withSystemPrompt(String systemPrompt) {
        return new Agent(this.name, systemPrompt, this.memory, this.tools, this.maxIterations, this.temperature,
                this.episodicMemory, systemPrompt, this.latestRun);
    }

    public Agent withMaxIterations(int maxIterations) {
        return new Agent(this.name, this.systemPrompt, this.memory, this.tools, maxIterations, this.temperature,
                this.episodicMemory, this.instructions, this.latestRun);
    }

    public Agent withTemperature(float temperature) {
        return new Agent(this.name, this.systemPrompt, this.memory, this.tools, this.maxIterations, temperature,
                this.episodicMemory, this.instructions, this.latestRun);
    }

    public Agent withEpisodicMemory() {
        return withEpisodicMemory(EpisodicMemoryStore.forAgent(this.name));
    }

    public Agent withSharedEpisodicMemory() {
        return withEpisodicMemory(new EpisodicMemoryStore());
    }

    public Agent withEpisodicMemory(EpisodicMemoryStore store) {
        var catalog = store.catalog();
        var enrichedPrompt = catalog.isEmpty()
                ? this.systemPrompt
                : this.systemPrompt + "\n\n" + catalog;
        var agent = new Agent(this.name, enrichedPrompt, this.memory, this.tools, this.maxIterations,
                this.temperature, store, this.instructions, this.latestRun);
        agent.tools.put("store_memory", new StoreMemoryTool(store));
        agent.tools.put("recall_memory", new RecallMemoryTool(store));
        agent.tools.put("search_memory", new SearchMemoryTool(store));
        return agent;
    }

    /// Opt-in: the tool definition ships with every request, so it is worth its cost
    /// only while an agent's instructions are still being worked on.
    public Agent withImprovementLog() {
        return withImprovementLog(ImprovementLog.forAgent(this.name));
    }

    public Agent withImprovementLog(ImprovementLog log) {
        var agent = new Agent(this.name, this.systemPrompt, this.memory, this.tools, this.maxIterations,
                this.temperature, this.episodicMemory, this.instructions, this.latestRun);
        agent.tools.put("report_improvement", new ReportImprovementTool(log));
        return agent;
    }

    public Agent withSubAgent(Agent childAgent) {
        return withTool(new SubAgentTool(childAgent));
    }

    public Agent withSequentialSubAgent(Agent childAgent) {
        return withTool(new SubAgentTool(childAgent, false));
    }

    public Agent withHttpServer(int port) {
        AgentHttpServer.start(sessionEngine(), port);
        return this;
    }

    /// Serves chat over HTTP like [#withHttpServer(int)] and the browser console with it,
    /// at the root of the same port.
    public Agent withConsole(int port) {
        AgentHttpServer.startWithConsole(sessionEngine(), port);
        return this;
    }

    public Agent withAgentCoreServer(int port) {
        AgentCoreServer.start(sessionEngine(), port);
        return this;
    }

    ChatEngine sessionEngine() {
        var perSession = new ConcurrentHashMap<String, Agent>();
        return (sessionId, message) -> perSession
                .computeIfAbsent(sessionId, id -> cloneForSession())
                .chat(message);
    }

    Agent cloneForSession() {
        return new Agent(this.name, this.systemPrompt, new Memory(), this.tools,
                this.maxIterations, this.temperature, this.episodicMemory, this.instructions,
                new AtomicReference<>());
    }

    public Agent withSkills() {
        return withSkills(SkillStore.forAgent(this.name));
    }

    public Agent withSkillsFromDirectory(String path) {
        return withSkills(new SkillStore(List.of(Path.of(path))));
    }

    public Agent withSkillsNamed(String... names) {
        return withSkills(SkillStore.forAgent(this.name).filtered(Set.of(names)));
    }

    public Agent withSkills(SkillStore store) {
        var catalog = store.catalog();
        var addition = catalog.isEmpty() ? "" : "\n\n" + catalog;
        var agent = new Agent(this.name, this.systemPrompt + addition, this.memory, this.tools, this.maxIterations,
                this.temperature, this.episodicMemory, this.instructions + addition, this.latestRun);
        agent.tools.put("load_skill", new LoadSkillTool(store));
        return agent;
    }

    public Agent withEagerSkills(String... names) {
        return withEagerSkills(SkillStore.forAgent(this.name).filtered(Set.of(names)));
    }

    public Agent withEagerSkills(SkillStore store) {
        var inlined = store.inlinedSkills();
        if (inlined.isEmpty()) {
            return this;
        }
        var addition = "\n\n" + inlined;
        return new Agent(this.name, this.systemPrompt + addition, this.memory, this.tools,
                this.maxIterations, this.temperature, this.episodicMemory, this.instructions + addition, this.latestRun);
    }

    Answer chatLoop(String userMessage, ProgressBar progress) {
        /// Where output goes is settled before any is produced, so everything this run reports
        /// lands in one place. Both are declined for a sub-agent: the loop already running owns
        /// them, and it is the one this run belongs to.
        LogSink.directDiagnostics(this.name);
        EventCapture.recordEvents(this.name);
        var toolCounts = new HashMap<String, Integer>();
        /// Blank and depth 0 for a top-level chat; the delegating run and its depth when a
        /// sub-agent is running, which is what links a child run back into the tree.
        var parent = Correlations.current();
        var run = Correlation.start(parent);
        /// The message that started this loop is recorded already, so anything beyond it is
        /// an earlier exchange.
        var continued = this.memory.size() > 1;
        var current = startRun(run.runId(), continued);
        var harnessId = recordHarness(run.runId());
        PromptEvent.record(this.name, run.runId(), this.systemPrompt, userMessage);
        String lastText = null;
        /// What an exception leaves behind; every regular end of the loop names its own reason.
        String exitReason = Answer.FAILED;
        int turns = 0;
        try {
        for (int iteration = 0; iteration < this.maxIterations; iteration++) {
            turns = iteration + 1;
            var correlation = run.atIteration(iteration);
            var turnEvent = AgentTurnEvent.of(this.name, correlation, parent, current.sessionId());
            turnEvent.begin();
            try {
                var toolChoice = ToolChoice.forTurn(iteration, continued, hasWorkingTools());
                var response = ScopedValue.where(Correlations.CURRENT, correlation)
                        .call(() -> LLM.invoke(
                                this.systemPrompt,
                                this.memory.toJSON(),
                                toolDefinitions(),
                                this.temperature,
                                toolChoice));
                progress.addLLMInvocation();
                progress.update(iteration + 1, RunTally.runningTokens(run.runId()));

                turnEvent.stopReason = response.stopReason();
                var toolUses = response.toolUses();
                turnEvent.toolUseCount = toolUses.size();
                var text = response.text();
                if (!text.isEmpty()) {
                    lastText = text;
                }
                toolUses.forEach(tu -> toolCounts.merge(tu.name(), 1, Integer::sum));

                if (!response.requestsTools()) {
                    turnEvent.terminal = true;
                    exitReason = response.stopReason();
                    if (!text.isEmpty()) {
                        this.memory.addAssistantMessage(text);
                        Log.answer(text);
                    }
                    return new Answer(text, exitReason);
                }

                this.memory.addMessage(Message.withContentBlocks("assistant", response.content()));

                var invocations = toolInvocations();
                var plan = invocations.plan(toolUses);
                turnEvent.parallelToolCount = plan.parallel().size();
                turnEvent.sequentialToolCount = plan.sequential().size();
                var toolResults = invocations.execute(plan, correlation);
                progress.addToolInvocations(toolUses.size());
                var message = Message.withContentBlocks("user", toolResults);
                this.memory.addMessage(message);
            } finally {
                if (turnEvent.shouldCommit()) {
                    turnEvent.commit();
                }
            }
        }

        exitReason = "max_iterations";
        Log.warning("max iterations reached (" + this.maxIterations + ")");
        return new Answer("Max iterations reached", exitReason);
        } finally {
            Log.agent("loop end (%s) memory=%d messages tool_counts=%s"
                    .formatted(exitReason, this.memory.size(), toolCounts));
            if (lastText != null) {
                Log.agent("last assistant text: " + Log.truncate(lastText, 500));
            }
            storeTranscript(current, parent.runId(), harnessId, exitReason, turns);
            progress.summary(RunTally.runningTokens(run.runId()));
            RunTally.discard(run.runId());
        }
    }

    /// A conversation handed over with a history but without a run it came from opens a session of
    /// its own: there is no earlier run to name.
    Run startRun(String runId, boolean continued) {
        var previous = this.latestRun.get();
        var current = continued && previous != null ? previous.continuedBy(runId) : Run.opening(runId);
        this.latestRun.set(current);
        return current;
    }

    /// Recorded before the first turn, so a run that dies in it still says what it ran on.
    /// Answers the harness id, blank when it could not be worked out: a run is never held up by
    /// its own auditing.
    String recordHarness(String runId) {
        try {
            var harness = harness();
            var event = HarnessEvent.of(this.name, runId, harness);
            if (event.shouldCommit()) {
                event.commit();
            }
            if (TranscriptLog.enabled()) {
                TranscriptLog.forAgent(this.name).saveHarness(event.harnessId, harness.toFields());
            }
            return event.harnessId;
        } catch (RuntimeException e) {
            Log.warning("could not record the harness of run " + runId + ": " + e.getMessage());
            return "";
        }
    }

    Harness harness() {
        var parameters = LLM.parameters(this.temperature)
                .put("first_tool_call_required", ToolChoice.forTurn(0, false, hasWorkingTools()) == ToolChoice.required);
        return new Harness(version, LLM.providerName(), parameters.toString(), this.maxIterations,
                this.instructions, toolDefinitions().toString(), loadableSkills());
    }

    /// Sorted by name because a directory listing, which is where the skills come from, promises
    /// no order.
    String loadableSkills() {
        return this.tools.values().stream()
                .filter(LoadSkillTool.class::isInstance)
                .map(LoadSkillTool.class::cast)
                .flatMap(tool -> tool.skills().stream())
                .sorted(Comparator.comparing(Skill::name))
                .map(Skill::promptSection)
                .collect(Collectors.joining("\n\n"));
    }

    /// Sorted by name so equal tool sets serialize byte-identically: the definitions render
    /// at the very front of the cached prompt prefix, where a `HashMap`'s incidental order
    /// would otherwise decide whether parallel sessions of the same agent share a cache entry.
    JSONArray toolDefinitions() {
        var array = new JSONArray();
        this.tools.values().stream()
                .sorted(Comparator.comparing(Tool::toolName))
                .map(Tool::toToolDefinition)
                .forEach(array::put);
        return array;
    }

    /// The improvement report is a side channel: it says something about the instructions
    /// and does nothing for the task, so it is no tool to open a conversation with.
    boolean hasWorkingTools() {
        return this.tools.values().stream()
                .anyMatch(tool -> !(tool instanceof ReportImprovementTool));
    }

    ToolInvocations toolInvocations() {
        return new ToolInvocations(this.name, this.tools);
    }

    public String act() {
        return chat("go");
    }

    /// The model name reported by the most recent LLM response — the model actually served,
    /// which can differ from the configured one (529 fallback, lightmetal's own config).
    /// `"unknown"` before the first chat / act invocation.
    public String modelName() {
        return LLM.servedModelName();
    }

    public String chat(String userMessage) {
        return converse(userMessage).text();
    }

    /// Like [#chat(String)], and says how the loop ended with it. Every ending reads as text, so
    /// a caller that has to tell a failed run from an answered one cannot do so by the text.
    public Answer converse(String userMessage) {
        Objects.requireNonNull(userMessage, "Chat requires a message, use act() for agentic workflows");
        Log.prompt(userMessage);
        this.memory.addUserMessage(userMessage);

        var progress = new ProgressBar(this.maxIterations);
        try {
            return chatLoop(userMessage, progress);
        } catch (RuntimeException e) {
            var summary = Errors.summarize(e);
            Log.error(summary);
            return new Answer(summary, Answer.FAILED);
        }
    }

    /// The payload half of the claim check: the events of this run carry `runId`, this stores
    /// what was actually said under the same key. Off unless `transcripts.enabled` says
    /// otherwise — writing every conversation to disk is the user's decision.
    void storeTranscript(Run run, String parentRunId, String harnessId, String exitReason, int turns) {
        if (!TranscriptLog.enabled()) {
            return;
        }
        TranscriptLog.forAgent(this.name)
                .save(Transcript.of(run.runId(), this.name, exitReason, turns, this.memory.toJSON().toString())
                        .ranOn(harnessId)
                        .delegatedBy(parentRunId)
                        .inSession(run.sessionId()));
    }

    /// Records whether the latest run did its task. The loop cannot know: a model that stops on its
    /// own reports the same whether its answer is right or wrong. Rating a run again replaces the
    /// earlier rating. The reason is kept with the transcript only.
    public void rate(boolean succeeded, String reason) {
        var latest = this.latestRun.get();
        if (latest == null) {
            throw new IllegalStateException("Nothing to rate, agent " + this.name + " has not run yet");
        }
        RatingEvent.record(this.name, latest.runId(), succeeded);
        storeRating(latest.runId(), Rating.of(succeeded), reason);
    }

    void storeRating(String runId, Rating rating, String reason) {
        if (!TranscriptLog.enabled()) {
            return;
        }
        try {
            TranscriptLog.forAgent(this.name).rate(runId, rating, reason);
        } catch (RuntimeException e) {
            Log.warning("could not store the rating of run " + runId + ": " + e.getMessage());
        }
    }

    public void clearMemory() {
        this.memory.clear();
    }
}
