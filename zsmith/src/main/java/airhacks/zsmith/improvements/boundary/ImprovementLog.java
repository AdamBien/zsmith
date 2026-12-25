package airhacks.zsmith.improvements.boundary;

import static airhacks.zsmith.improvements.Requirement.Rn.*;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.htmldb.boundary.HtmlStore;
import airhacks.zsmith.improvements.Requirement;
import airhacks.zsmith.improvements.entity.Improvement;
import airhacks.zsmith.logging.control.Log;

/// An `improvements` table in the agent's own database, alongside its memories. The
/// generated index makes the backlog a page to read rather than a file to grep.
///
/// The sessions of a served agent share one log, so its operations exclude each other: adding a
/// run to a kept report reads the page and writes it back.
public class ImprovementLog {

    static final String IMPROVEMENTS_TABLE = "improvements";
    static final DateTimeFormatter KEY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")
            .withZone(ZoneOffset.UTC);

    /// By the key of the page each report is kept on.
    private final Map<String, Improvement> improvements = new LinkedHashMap<>();
    private final HtmlStore store;

    public ImprovementLog(Path databaseRoot) {
        this.store = new HtmlStore(databaseRoot);
        load();
    }

    @Requirement(R4_1)
    public static ImprovementLog forAgent(String agentName) {
        return new ImprovementLog(ZCfg.agentDatabase(agentName));
    }

    /// Answers false when this gap is already on the backlog, so an agent hitting the
    /// same missing instruction in every turn reports it once. The runs it was met in are
    /// added to the report already kept.
    @Requirement({ R1_1, R1_8, R1_9, R2_1, R2_2, R2_3, R2_4, R2_5, R4_2 })
    public synchronized boolean report(Improvement improvement) {
        var kept = keyOfSame(improvement);
        if (kept.isPresent()) {
            Log.memory("improvement already reported: " + improvement.headline());
            addRuns(kept.get(), improvement.runs());
            return false;
        }
        this.improvements.put(save(improvement), improvement);
        return true;
    }

    Optional<String> keyOfSame(Improvement improvement) {
        return this.improvements.entrySet().stream()
                .filter(kept -> improvement.isSameObservation(kept.getValue()))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    /// Goes by the page rather than by what was loaded: another process of the agent may have
    /// added a run since, and a reader may have added fields of their own.
    void addRuns(String key, List<String> runs) {
        try {
            var page = this.store.get(IMPROVEMENTS_TABLE, key);
            if (page.isEmpty()) {
                return;
            }
            var fields = new TreeMap<>(page.get().fields());
            var kept = Improvement.fromFields(fields);
            var met = kept.metIn(runs);
            this.improvements.put(key, met);
            if (!met.equals(kept)) {
                fields.putAll(met.toFields());
                this.store.put(IMPROVEMENTS_TABLE, key, fields);
            }
        } catch (IllegalArgumentException | IllegalStateException | UncheckedIOException e) {
            Log.warning("could not add a run to improvement " + key + ": " + e.getMessage());
        }
    }

    @Requirement(R3_1)
    public synchronized List<Improvement> all() {
        return this.improvements.values().stream()
                .sorted(Comparator.comparing(Improvement::timestamp))
                .toList();
    }

    @Requirement(R5_1)
    public synchronized void clear() {
        this.improvements.clear();
        this.store.removeTable(IMPROVEMENTS_TABLE);
    }

    String save(Improvement improvement) {
        return this.store.append(IMPROVEMENTS_TABLE, keyOf(improvement), improvement.toFields());
    }

    @Requirement({ R3_2, R3_3, R3_4 })
    void load() {
        for (var key : this.store.keys(IMPROVEMENTS_TABLE)) {
            read(key).ifPresent(improvement -> this.improvements.put(key, improvement));
        }
    }

    Optional<Improvement> read(String key) {
        try {
            return this.store.get(IMPROVEMENTS_TABLE, key).map(entry -> Improvement.fromFields(entry.fields()));
        } catch (IllegalArgumentException | IllegalStateException | UncheckedIOException e) {
            Log.warning("skipping unreadable improvement " + key + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    static String keyOf(Improvement improvement) {
        return KEY_FORMAT.format(instantOf(improvement.timestamp()));
    }

    static Instant instantOf(String timestamp) {
        if (timestamp == null) {
            return Instant.now();
        }
        try {
            return Instant.parse(timestamp);
        } catch (DateTimeParseException _) {
            return Instant.now();
        }
    }
}
