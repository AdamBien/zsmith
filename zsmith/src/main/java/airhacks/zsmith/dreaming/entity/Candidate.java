package airhacks.zsmith.dreaming.entity;

import java.util.List;
import java.util.stream.Stream;

import airhacks.zsmith.episodicmemory.entity.Episode;

/// The reorganized memories a dream proposes, with the report of how they came about.
/// Nothing reads a candidate as memory until it is adopted.
public record Candidate(List<Episode> memories, DreamReport report) {

    public Candidate {
        memories = List.copyOf(memories);
    }

    /// Whether the dream that produced this candidate already knew the memory — as one it
    /// carried over, merged or left out. A memory it did not know was stored afterwards.
    public boolean knows(Episode memory) {
        var consumed = this.report.changes().stream().flatMap(change -> change.consumed().stream());
        return Stream.concat(this.memories.stream(), consumed).anyMatch(memory::isSameMemory);
    }
}
