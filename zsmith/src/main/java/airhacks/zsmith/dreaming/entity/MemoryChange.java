package airhacks.zsmith.dreaming.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import airhacks.zsmith.episodicmemory.entity.Episode;
import airhacks.zsmith.episodicmemory.entity.MemoryType;
import airhacks.zsmith.json.JSONArray;

/// One difference between a dreamt memory store and its candidate, with what it came from:
/// the sources of a merge, what superseded a memory, or the run that showed a new fact.
///
/// `statement` is the merged or added memory for those kinds, and the memory left out for
/// a superseded one.
public record MemoryChange(Kind kind, String statement, MemoryType type, List<String> sources, String supersededBy,
        String run) {

    public enum Kind {
        merged, superseded, added
    }

    static final String KIND = "kind";
    static final String STATEMENT = "statement";
    static final String TYPE = "type";
    static final String SOURCES = "sources";
    static final String SUPERSEDED_BY = "supersededBy";
    static final String RUN = "run";

    public MemoryChange {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    public static MemoryChange merged(Episode merged, List<Episode> sources) {
        return new MemoryChange(Kind.merged, merged.content(), merged.type(),
                sources.stream().map(Episode::content).toList(), null, null);
    }

    public static MemoryChange superseded(Episode memory, String supersededBy) {
        return new MemoryChange(Kind.superseded, memory.content(), memory.type(), List.of(), supersededBy, null);
    }

    public static MemoryChange added(Episode memory, String run) {
        return new MemoryChange(Kind.added, memory.content(), memory.type(), List.of(), null, run);
    }

    public boolean is(Kind kind) {
        return this.kind == kind;
    }

    /// The memories of the dreamt store this change consumed, so adoption can tell them
    /// from memories stored after the dream started.
    public List<Episode> consumed() {
        return switch (this.kind) {
            case merged -> this.sources.stream().map(source -> Episode.of(source, this.type)).toList();
            case superseded -> List.of(Episode.of(this.statement, this.type));
            case added -> List.of();
        };
    }

    public SortedMap<String, String> toFields() {
        var fields = new TreeMap<String, String>();
        fields.put(KIND, this.kind.name());
        fields.put(STATEMENT, this.statement);
        if (this.type != null) {
            fields.put(TYPE, this.type.name());
        }
        if (!this.sources.isEmpty()) {
            fields.put(SOURCES, new JSONArray(this.sources).toString());
        }
        if (this.supersededBy != null) {
            fields.put(SUPERSEDED_BY, this.supersededBy);
        }
        if (this.run != null) {
            fields.put(RUN, this.run);
        }
        return fields;
    }

    public static MemoryChange fromFields(Map<String, String> fields) {
        return new MemoryChange(Kind.valueOf(fields.get(KIND)), fields.get(STATEMENT),
                MemoryType.fromString(fields.get(TYPE)), sourcesOf(fields.get(SOURCES)),
                fields.get(SUPERSEDED_BY), fields.get(RUN));
    }

    static List<String> sourcesOf(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        var array = new JSONArray(json);
        var sources = new ArrayList<String>();
        for (var index = 0; index < array.length(); index++) {
            sources.add(array.getString(index));
        }
        return sources;
    }
}
