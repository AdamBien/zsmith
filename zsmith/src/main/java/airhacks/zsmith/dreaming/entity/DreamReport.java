package airhacks.zsmith.dreaming.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import airhacks.zsmith.dreaming.entity.MemoryChange.Kind;
import airhacks.zsmith.improvements.entity.Improvement;
import airhacks.zsmith.json.JSONArray;

/// What one dream did: how it ended, every change it proposes to the memories, the gap
/// reports it proposes for the agent's instructions, and the runs whose transcripts it read.
public record DreamReport(Outcome outcome, Scope scope, String startedAt, List<MemoryChange> changes,
        List<Improvement> gapReports, List<String> runs) {

    public enum Outcome {
        /// A candidate store waits for adoption or discard.
        candidate,
        /// Neither a memory nor an unread transcript was there to dream from.
        nothingToDream,
        /// The dream proposed no change and no gap report.
        noChange
    }

    /// Which memories of a database a dream covers.
    public enum Scope {
        /// What an agent learned: every memory that is not about the user.
        agent,
        /// The memories about the user every agent shares.
        shared
    }

    static final String SCOPE = "scope";
    static final String STARTED_AT = "startedAt";
    static final String RUNS = "runs";

    public DreamReport {
        changes = List.copyOf(changes);
        gapReports = List.copyOf(gapReports);
        runs = List.copyOf(runs);
    }

    public static DreamReport nothingToDream(Scope scope, String startedAt) {
        return new DreamReport(Outcome.nothingToDream, scope, startedAt, List.of(), List.of(), List.of());
    }

    public static DreamReport of(Scope scope, String startedAt, List<MemoryChange> changes,
            List<Improvement> gapReports, List<String> runs) {
        var outcome = changes.isEmpty() && gapReports.isEmpty() ? Outcome.noChange : Outcome.candidate;
        return new DreamReport(outcome, scope, startedAt, changes, gapReports, runs);
    }

    public boolean hasCandidate() {
        return this.outcome == Outcome.candidate;
    }

    public List<MemoryChange> changes(Kind kind) {
        return this.changes.stream().filter(change -> change.is(kind)).toList();
    }

    /// The header of the report; changes and gap reports are records of their own.
    public SortedMap<String, String> toFields() {
        var fields = new TreeMap<String, String>();
        fields.put(SCOPE, this.scope.name());
        fields.put(STARTED_AT, this.startedAt);
        fields.put(RUNS, new JSONArray(this.runs).toString());
        return fields;
    }

    public static DreamReport fromFields(Map<String, String> fields, List<MemoryChange> changes,
            List<Improvement> gapReports) {
        return new DreamReport(Outcome.candidate, Scope.valueOf(fields.get(SCOPE)), fields.get(STARTED_AT), changes,
                gapReports, runsOf(fields.get(RUNS)));
    }

    static List<String> runsOf(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        var array = new JSONArray(json);
        var runs = new ArrayList<String>();
        for (var index = 0; index < array.length(); index++) {
            runs.add(array.getString(index));
        }
        return runs;
    }
}
