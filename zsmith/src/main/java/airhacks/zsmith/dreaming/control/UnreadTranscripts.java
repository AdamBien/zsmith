package airhacks.zsmith.dreaming.control;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import airhacks.zsmith.htmldb.boundary.HtmlStore;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;
import airhacks.zsmith.transcripts.entity.Transcript;

/// Which transcripts of an agent no adopted dream has read yet. The marks are a `dreamt`
/// table in the agent's own database, one record per run, written on adoption only — a
/// discarded dream marks nothing, so a later dream reads its transcripts again.
public record UnreadTranscripts(TranscriptLog transcripts, HtmlStore marks) {

    static final String DREAMT_TABLE = "dreamt";
    static final String RUN_ID = "runId";
    static final String ADOPTED = "adopted";

    public UnreadTranscripts(Path databaseRoot) {
        this(new TranscriptLog(databaseRoot), new HtmlStore(databaseRoot));
    }

    /// The newest unread transcripts, at most `limit` of them. A transcript that cannot be
    /// read is skipped and does not count against the limit.
    public List<Transcript> newest(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        var read = this.marks.keys(DREAMT_TABLE);
        return this.transcripts.runIds().stream()
                .filter(runId -> !read.contains(runId))
                .map(this::read)
                .flatMap(Optional::stream)
                .sorted(Comparator.comparing(Transcript::timestamp).reversed())
                .limit(limit)
                .toList();
    }

    Optional<Transcript> read(String runId) {
        try {
            return this.transcripts.read(runId);
        } catch (RuntimeException e) {
            Log.warning("skipping unreadable transcript " + runId + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    /// What the agent was instructed by when the newest of these transcripts was written, the
    /// newest first. The older ones are not consulted: a dream proposes gaps to close now.
    public Optional<Map<String, String>> latestHarness(List<Transcript> newestFirst) {
        return newestFirst.stream()
                .map(Transcript::harness)
                .filter(harness -> !harness.isBlank())
                .findFirst()
                .flatMap(this.transcripts::harness);
    }

    public void markRead(List<String> runIds) {
        var adopted = Instant.now().toString();
        for (var runId : runIds) {
            var fields = new TreeMap<String, String>();
            fields.put(RUN_ID, runId);
            fields.put(ADOPTED, adopted);
            try {
                this.marks.put(DREAMT_TABLE, runId, fields);
            } catch (IllegalArgumentException | UncheckedIOException e) {
                Log.warning("could not mark transcript " + runId + " as read: " + e.getMessage());
            }
        }
    }
}
