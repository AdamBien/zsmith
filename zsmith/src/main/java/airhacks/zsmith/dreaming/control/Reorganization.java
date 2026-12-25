package airhacks.zsmith.dreaming.control;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import airhacks.zsmith.dreaming.entity.Candidate;
import airhacks.zsmith.dreaming.entity.DreamReport;
import airhacks.zsmith.dreaming.entity.DreamReport.Scope;
import airhacks.zsmith.dreaming.entity.MemoryChange;
import airhacks.zsmith.episodicmemory.entity.Episode;
import airhacks.zsmith.episodicmemory.entity.MemoryType;
import airhacks.zsmith.improvements.entity.ArtifactKind;
import airhacks.zsmith.improvements.entity.Improvement;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.logging.control.Log;

/// Turns the changes a model proposes into a candidate. The model only names what to
/// merge, supersede and add; every memory it does not name is carried over untouched, so
/// what a dream can get wrong is bounded by what it lists.
///
/// One change that cannot be applied fails the whole dream: a change naming a memory that
/// does not exist shows the model misread the store.
///
/// `sessions` holds, for every run the dream read, the session it belongs to.
public record Reorganization(List<Episode> memories, Map<String, String> sessions, Scope scope, String startedAt) {

    static final String MERGE = "merge";
    static final String SUPERSEDE = "supersede";
    static final String ADD = "add";
    static final String GAPS = "gaps";

    /// A mistake counts as recurring from this many sessions on. Runs would not do: a later run
    /// of a session repeats the conversation of the earlier ones, mistakes included.
    static final int RECURRING = 2;

    public Candidate apply(String answer) {
        var proposal = parse(answer);
        var byId = new HashMap<String, Episode>();
        for (var index = 0; index < this.memories.size(); index++) {
            byId.put(Prompt.idOf(index), this.memories.get(index));
        }
        var consumed = new HashSet<String>();
        var changes = new ArrayList<MemoryChange>();
        var merged = merge(array(proposal, MERGE), byId, consumed, changes);
        supersede(array(proposal, SUPERSEDE), byId, consumed, changes);

        var result = new ArrayList<Episode>();
        for (var index = 0; index < this.memories.size(); index++) {
            if (!consumed.contains(Prompt.idOf(index))) {
                result.add(this.memories.get(index));
            }
        }
        result.addAll(merged);
        add(array(proposal, ADD), result, changes);

        var gapReports = gapReports(array(proposal, GAPS));
        var report = DreamReport.of(this.scope, this.startedAt, changes, gapReports, List.copyOf(this.sessions.keySet()));
        return new Candidate(result, report);
    }

    List<Episode> merge(JSONArray merges, Map<String, Episode> byId, Set<String> consumed,
            List<MemoryChange> changes) {
        var merged = new ArrayList<Episode>();
        for (var index = 0; index < merges.length(); index++) {
            var merge = merges.getJSONObject(index);
            var ids = strings(array(merge, "sources"));
            if (new HashSet<>(ids).size() < 2) {
                throw inapplicable("a merge needs at least 2 distinct sources but names " + ids);
            }
            var sources = ids.stream().map(id -> take(id, byId, consumed)).toList();
            var type = sources.getFirst().type();
            if (sources.stream().anyMatch(source -> source.type() != type)) {
                throw inapplicable("a merge of " + ids + " mixes memories of different types");
            }
            var result = new Episode(statementOf(merge, "merge of " + ids), mostRecent(sources), type);
            merged.add(result);
            changes.add(MemoryChange.merged(result, sources));
        }
        return merged;
    }

    void supersede(JSONArray supersedes, Map<String, Episode> byId, Set<String> consumed,
            List<MemoryChange> changes) {
        var superseding = new ArrayList<String>();
        for (var index = 0; index < supersedes.length(); index++) {
            var supersede = supersedes.getJSONObject(index);
            var id = supersede.optString("memory", "");
            var memory = take(id, byId, consumed);
            var byMemory = supersede.optString("by_memory", "");
            var byRun = supersede.optString("by_run", "");
            if (byMemory.isBlank() == byRun.isBlank()) {
                throw inapplicable("superseding " + id + " needs exactly one of by_memory and by_run");
            }
            if (byMemory.isBlank()) {
                changes.add(MemoryChange.superseded(memory, "run " + knownRun(byRun)));
                continue;
            }
            if (byMemory.equals(id) || !byId.containsKey(byMemory)) {
                throw inapplicable(id + " cannot be superseded by " + byMemory);
            }
            superseding.add(byMemory);
            changes.add(MemoryChange.superseded(memory, byId.get(byMemory).content()));
        }
        // a memory that is itself left out or merged away supersedes nothing
        superseding.stream().filter(consumed::contains).findFirst().ifPresent(id -> {
            throw inapplicable(id + " supersedes a memory but is itself merged or superseded");
        });
    }

    void add(JSONArray adds, List<Episode> result, List<MemoryChange> changes) {
        for (var index = 0; index < adds.length(); index++) {
            var add = adds.getJSONObject(index);
            var run = knownRun(add.optString("run", ""));
            var memory = new Episode(statementOf(add, "an added memory"), this.startedAt, typeOf(add));
            if (!inScope(memory) || result.stream().anyMatch(memory::isSameMemory)) {
                continue;
            }
            result.add(memory);
            changes.add(MemoryChange.added(memory, run));
        }
    }

    List<Improvement> gapReports(JSONArray gaps) {
        var gapReports = new ArrayList<Improvement>();
        for (var index = 0; index < gaps.length(); index++) {
            var gap = gaps.getJSONObject(index);
            var shownIn = new LinkedHashSet<>(strings(array(gap, "runs")));
            shownIn.forEach(this::knownRun);
            if (sessionsOf(shownIn) < RECURRING) {
                continue;
            }
            try {
                var gapReport = new Improvement(ArtifactKind.fromString(text(gap, "artifact")), text(gap, "name"),
                        text(gap, "observation"), text(gap, "trigger"), text(gap, "suggestion"), this.startedAt,
                        List.copyOf(shownIn));
                if (gapReports.stream().noneMatch(gapReport::isSameObservation)) {
                    gapReports.add(gapReport);
                }
            } catch (IllegalArgumentException e) {
                // a misfiled gap report says nothing about how the model read the memories,
                // so it is left out and the memory changes stand
                Log.warning("gap report left out: " + e.getMessage());
            }
        }
        return gapReports;
    }

    long sessionsOf(Set<String> runs) {
        return runs.stream().map(this.sessions::get).distinct().count();
    }

    /// A dream of one scope neither reads nor writes the other.
    boolean inScope(Episode memory) {
        return inScope(memory, this.scope);
    }

    public static boolean inScope(Episode memory, Scope scope) {
        return memory.hasType(MemoryType.user) == (scope == Scope.shared);
    }

    Episode take(String id, Map<String, Episode> byId, Set<String> consumed) {
        var memory = byId.get(id);
        if (memory == null) {
            throw inapplicable("there is no memory " + id);
        }
        if (!consumed.add(id)) {
            throw inapplicable("memory " + id + " is named by more than one change");
        }
        return memory;
    }

    String knownRun(String run) {
        if (!this.sessions.containsKey(run)) {
            throw inapplicable("the dream read no transcript of run '" + run + "'");
        }
        return run;
    }

    static String statementOf(JSONObject change, String what) {
        var statement = change.optString("statement", "");
        if (statement.isBlank()) {
            throw inapplicable(what + " carries no statement");
        }
        return statement.strip();
    }

    static MemoryType typeOf(JSONObject add) {
        try {
            return MemoryType.fromString(text(add, "type"));
        } catch (IllegalArgumentException _) {
            throw inapplicable("an added memory carries the unknown type '" + add.optString("type") + "'");
        }
    }

    /// The merged memory is as recent as the last time its fact was stated.
    static String mostRecent(List<Episode> sources) {
        return sources.stream()
                .max(Comparator.comparing(Reorganization::instantOf))
                .map(Episode::timestamp)
                .orElseThrow();
    }

    static Instant instantOf(Episode memory) {
        try {
            return Instant.parse(memory.timestamp());
        } catch (DateTimeParseException _) {
            return Instant.EPOCH;
        }
    }

    /// Models wrap JSON in prose and code fences; what counts is the outermost object.
    static JSONObject parse(String answer) {
        var text = answer == null ? "" : answer;
        var start = text.indexOf('{');
        var end = text.lastIndexOf('}');
        if (start < 0 || end < start) {
            throw inapplicable("the answer of the model holds no JSON object");
        }
        try {
            return new JSONObject(text.substring(start, end + 1));
        } catch (RuntimeException e) {
            throw inapplicable("the answer of the model is not valid JSON: " + e.getMessage());
        }
    }

    static JSONArray array(JSONObject object, String name) {
        if (!object.has(name) || object.isNull(name)) {
            return new JSONArray();
        }
        var array = object.optJSONArray(name);
        if (array == null) {
            throw inapplicable("'" + name + "' is not a list");
        }
        for (var index = 0; index < array.length(); index++) {
            if (name.equals("sources") || name.equals("runs")) {
                continue;
            }
            if (array.optJSONObject(index) == null) {
                throw inapplicable("'" + name + "' holds something that is not a change");
            }
        }
        return array;
    }

    static List<String> strings(JSONArray array) {
        var strings = new ArrayList<String>();
        for (var index = 0; index < array.length(); index++) {
            strings.add(String.valueOf(array.get(index)));
        }
        return strings;
    }

    static String text(JSONObject object, String name) {
        var text = object.has(name) && !object.isNull(name) ? object.optString(name, "") : "";
        return text.isBlank() ? null : text.strip();
    }

    static IllegalStateException inapplicable(String reason) {
        return new IllegalStateException("the proposed changes cannot be applied: " + reason);
    }
}
