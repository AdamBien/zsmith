package airhacks.zsmith.dreaming.boundary;

import static airhacks.zsmith.dreaming.Requirement.Rn.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.dreaming.Requirement;
import airhacks.zsmith.dreaming.control.CandidateStore;
import airhacks.zsmith.dreaming.control.Model;
import airhacks.zsmith.dreaming.control.Prompt;
import airhacks.zsmith.dreaming.control.Reorganization;
import airhacks.zsmith.dreaming.control.UnreadTranscripts;
import airhacks.zsmith.dreaming.entity.DreamReport;
import airhacks.zsmith.dreaming.entity.DreamReport.Scope;
import airhacks.zsmith.episodicmemory.boundary.EpisodicMemoryStore;
import airhacks.zsmith.episodicmemory.entity.Episode;
import airhacks.zsmith.improvements.boundary.ImprovementLog;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.transcripts.entity.Transcript;

/// The dreams of one memory database. A dream reads the memories, and for an agent its
/// unread transcripts, and leaves a candidate beside the database. Nothing changes what an
/// agent remembers until [#adoptDream()].
///
/// ```java
/// var dreams = Dreams.ofAgent("planner");
/// var report = dreams.dreamAgentMemory("focus on build conventions");
/// // browse ~/.zsmith/planner/memory.dream/, then
/// dreams.adoptDream();   // or dreams.discardDream();
/// ```
public class Dreams {

    /// How many unread transcripts one dream reads at most.
    public static final String TRANSCRIPTS_KEY = "zsmith.dreaming.transcripts.max";
    static final int DEFAULT_TRANSCRIPTS = 20;

    private final Path databaseRoot;
    private final Model model;
    private final int transcriptLimit;
    private final CandidateStore candidates;

    public Dreams(Path databaseRoot, Model model, int transcriptLimit) {
        this.databaseRoot = databaseRoot;
        this.model = model;
        this.transcriptLimit = transcriptLimit;
        this.candidates = new CandidateStore(databaseRoot);
    }

    /// The dreams of what a named agent learned, on the model `llm` is configured for.
    public static Dreams ofAgent(String agentName) {
        return configured(ZCfg.agentDatabase(agentName));
    }

    /// The dreams of the memories about the user every agent shares.
    public static Dreams ofSharedMemory() {
        return configured(ZCfg.sharedDatabase());
    }

    static Dreams configured(Path databaseRoot) {
        return new Dreams(databaseRoot, Model.CONFIGURED, ZCfg.integer(TRANSCRIPTS_KEY, DEFAULT_TRANSCRIPTS));
    }

    /// Where the waiting candidate can be browsed.
    public Path candidateRoot() {
        return this.candidates.candidateRoot();
    }

    @Requirement({ R1_1, R1_2, R1_3, R1_4, R1_5, R1_6, R1_7, R1_8, R2_1, R2_2, R2_3, R2_4, R2_5, R3_1, R5_1, R5_2,
            R5_3, R5_4, R6_1, R6_2, R6_3, R6_4, R6_5, R7_1, R7_2, R7_3, R7_4, R7_5, R7_6, R7_7 })
    public DreamReport dreamAgentMemory(String steering) {
        var unread = new UnreadTranscripts(this.databaseRoot);
        var transcripts = unread.newest(this.transcriptLimit);
        return dream(Scope.agent, transcripts, unread.latestHarness(transcripts), steering);
    }

    @Requirement({ R4_1, R4_2 })
    public DreamReport dreamSharedMemory(String steering) {
        return dream(Scope.shared, List.of(), Optional.empty(), steering);
    }

    /// Everything is worked out before anything is written, so a failed dream leaves both
    /// the memory store and an earlier waiting candidate as they were.
    DreamReport dream(Scope scope, List<Transcript> transcripts, Optional<Map<String, String>> harness, String steering) {
        var startedAt = Instant.now().toString();
        var memories = memoriesOf(scope);
        if (memories.isEmpty() && transcripts.isEmpty()) {
            Log.memory("nothing to dream in " + this.databaseRoot);
            return DreamReport.nothingToDream(scope, startedAt);
        }
        var sessions = transcripts.stream().collect(Collectors.toMap(Transcript::runId, Transcript::sessionOrRun));
        var answer = ask(Prompt.instructions(scope, steering), Prompt.material(memories, transcripts, harness));
        var candidate = new Reorganization(memories, sessions, scope, startedAt).apply(answer);
        var report = candidate.report();
        if (!report.hasCandidate()) {
            Log.memory("the dream changes nothing in " + this.databaseRoot);
            return report;
        }
        this.candidates.replace(candidate);
        Log.memory("dreamt %d changes and %d gap reports, waiting in %s".formatted(report.changes().size(),
                report.gapReports().size(), candidateRoot()));
        return report;
    }

    String ask(String instructions, String material) {
        try {
            return this.model.answer(instructions, material);
        } catch (RuntimeException e) {
            throw new IllegalStateException("the dream failed, the model gave no answer: " + e.getMessage(), e);
        }
    }

    List<Episode> memoriesOf(Scope scope) {
        return new EpisodicMemoryStore(this.databaseRoot).allEpisodes().stream()
                .filter(memory -> Reorganization.inScope(memory, scope))
                .toList();
    }

    @Requirement({ R5_5, R5_6 })
    public Optional<DreamReport> reviewDream() {
        return this.candidates.read().map(candidate -> candidate.report());
    }

    /// The replaced memories are backed up before the memory store is rewritten. Memories
    /// of the other scope stay exactly as they are.
    @Requirement({ R8_1, R8_2, R8_3, R8_4, R8_5, R8_6 })
    public DreamReport adoptDream() {
        var candidate = this.candidates.read()
                .orElseThrow(() -> new IllegalStateException("no dream waits for adoption in " + candidateRoot()));
        var report = candidate.report();
        var scope = report.scope();
        var memoryStore = new EpisodicMemoryStore(this.databaseRoot);
        var replaced = memoryStore.allEpisodes();
        var backup = this.candidates.backup(replaced);

        var storedSince = replaced.stream()
                .filter(memory -> Reorganization.inScope(memory, scope))
                .filter(memory -> !candidate.knows(memory))
                .toList();
        memoryStore.clear();
        replaced.stream().filter(memory -> !Reorganization.inScope(memory, scope)).forEach(memoryStore::store);
        candidate.memories().forEach(memoryStore::store);
        storedSince.forEach(memoryStore::store);

        if (!report.gapReports().isEmpty()) {
            var backlog = new ImprovementLog(this.databaseRoot);
            report.gapReports().forEach(backlog::report);
        }
        new UnreadTranscripts(this.databaseRoot).markRead(report.runs());
        this.candidates.discard();
        Log.memory("adopted the dream of %s, the replaced memories are kept in %s".formatted(this.databaseRoot, backup));
        return report;
    }

    @Requirement({ R9_1, R9_2, R9_3 })
    public boolean discardDream() {
        return this.candidates.discard();
    }
}
