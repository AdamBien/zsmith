package airhacks.zsmith.improvements.entity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;

/// A single reported gap in an agent's instructions.
///
/// `observation` and `trigger` are mandatory and `suggestion` is not, on purpose:
/// what the instruction failed to say, and the input that exposed it, are things
/// only the agent in that turn can supply. The rewrite is the reader's job.
///
/// `runs` are the runs the gap was reported from, each once and in the order they reported it:
/// the keys of the conversations that show it, and by their number how often it is met.
public record Improvement(ArtifactKind artifact, String name, String observation, String trigger,
        String suggestion, String timestamp, List<String> runs) {

    static final String ARTIFACT = "artifact";
    static final String NAME = "name";
    static final String OBSERVATION = "observation";
    static final String TRIGGER = "trigger";
    static final String SUGGESTION = "suggestion";
    static final String TIMESTAMP = "timestamp";
    static final String RUNS = "runs";
    static final String RUN_SEPARATOR = ", ";

    /// Names the system prompt, which has no name of its own.
    public static final String SYSTEM_PROMPT = "system";

    public Improvement {
        if (artifact == null) {
            throw new IllegalArgumentException("Improvement artifact must be one of " + ArtifactKind.names());
        }
        if (observation == null || observation.isBlank()) {
            throw new IllegalArgumentException("Improvement observation must not be empty");
        }
        if (trigger == null || trigger.isBlank()) {
            throw new IllegalArgumentException("Improvement trigger must not be empty");
        }
        if (name == null || name.isBlank()) {
            name = defaultName(artifact);
        }
        if (suggestion == null) {
            suggestion = "";
        }
        if (timestamp == null) {
            timestamp = Instant.now().toString();
        }
        runs = runs.stream()
                .filter(run -> !run.isBlank())
                .distinct()
                .toList();
    }

    public Improvement(ArtifactKind artifact, String name, String observation, String trigger,
            String suggestion, String timestamp) {
        this(artifact, name, observation, trigger, suggestion, timestamp, List.of());
    }

    /// Only the system prompt goes without a name; `system` for a skill or a tool would
    /// point the reader at the wrong artifact.
    static String defaultName(ArtifactKind artifact) {
        if (artifact != ArtifactKind.prompt) {
            throw new IllegalArgumentException("Improvement about a %s must name the %s".formatted(artifact, artifact));
        }
        return SYSTEM_PROMPT;
    }

    public static Improvement of(ArtifactKind artifact, String name, String observation, String trigger,
            String suggestion) {
        return new Improvement(artifact, name, observation, trigger, suggestion, null);
    }

    /// The same report, met in these runs as well.
    public Improvement metIn(List<String> runs) {
        return new Improvement(this.artifact, this.name, this.observation, this.trigger, this.suggestion,
                this.timestamp, Stream.concat(this.runs.stream(), runs.stream()).toList());
    }

    /// The same gap reported twice is one gap, however it was worded the second time
    /// around — the trigger and the wording of a suggestion may differ.
    public boolean isSameObservation(Improvement other) {
        return this.artifact == other.artifact()
                && this.name.equals(other.name())
                && this.observation.equals(other.observation());
    }

    public String headline() {
        return "%s %s: %s".formatted(this.artifact, this.name, this.observation);
    }

    public SortedMap<String, String> toFields() {
        var fields = new TreeMap<String, String>();
        fields.put(ARTIFACT, this.artifact.name());
        fields.put(NAME, this.name);
        fields.put(OBSERVATION, this.observation);
        fields.put(TRIGGER, this.trigger);
        fields.put(TIMESTAMP, this.timestamp);
        if (!this.suggestion.isBlank()) {
            fields.put(SUGGESTION, this.suggestion);
        }
        if (!this.runs.isEmpty()) {
            fields.put(RUNS, String.join(RUN_SEPARATOR, this.runs));
        }
        return fields;
    }

    public static Improvement fromFields(Map<String, String> fields) {
        return new Improvement(ArtifactKind.fromString(emptyToNull(fields.get(ARTIFACT))), fields.get(NAME),
                fields.get(OBSERVATION), fields.get(TRIGGER), fields.get(SUGGESTION), fields.get(TIMESTAMP),
                runsOf(fields.get(RUNS)));
    }

    static List<String> runsOf(String stored) {
        return stored == null ? List.of() : Stream.of(stored.split(",")).map(String::strip).toList();
    }

    static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
