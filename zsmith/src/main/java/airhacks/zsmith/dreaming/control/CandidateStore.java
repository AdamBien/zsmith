package airhacks.zsmith.dreaming.control;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import airhacks.zsmith.dreaming.entity.Candidate;
import airhacks.zsmith.dreaming.entity.DreamReport;
import airhacks.zsmith.dreaming.entity.MemoryChange;
import airhacks.zsmith.episodicmemory.boundary.EpisodicMemoryStore;
import airhacks.zsmith.episodicmemory.entity.Episode;
import airhacks.zsmith.htmldb.boundary.HtmlStore;
import airhacks.zsmith.improvements.entity.Improvement;
import airhacks.zsmith.logging.control.Log;

/// Where a candidate waits: a database of its own beside the dreamt one, so nothing that
/// reads the memory store ever sees it, and a developer can browse it like any memory.
///
/// ```
/// ~/.zsmith/planner/memory/                   the dreamt database
/// ~/.zsmith/planner/memory.dream/             the waiting candidate, at most one
/// ~/.zsmith/planner/memory.backup-<time>/     the memories an adopted dream replaced
/// ```
public record CandidateStore(Path databaseRoot) {

    static final String CANDIDATE_SUFFIX = ".dream";
    static final String BACKUP_SUFFIX = ".backup-";
    static final String DREAM_TABLE = "dream";
    static final String REPORT_KEY = "report";
    static final String CHANGES_TABLE = "changes";
    static final String GAP_REPORTS_TABLE = "gap-reports";
    static final DateTimeFormatter BACKUP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")
            .withZone(ZoneOffset.UTC);

    public Path candidateRoot() {
        return sibling(CANDIDATE_SUFFIX);
    }

    Path sibling(String suffix) {
        var database = this.databaseRoot.toAbsolutePath().normalize();
        return database.resolveSibling(database.getFileName() + suffix);
    }

    public boolean waits() {
        return Files.isDirectory(candidateRoot().resolve(DREAM_TABLE));
    }

    /// The report is written last, and its table is what makes a candidate wait: a write
    /// that fails half-way leaves a folder nobody takes for a candidate.
    public void replace(Candidate candidate) {
        discard();
        var memories = new EpisodicMemoryStore(candidateRoot());
        candidate.memories().forEach(memories::store);
        var pages = new HtmlStore(candidateRoot());
        var report = candidate.report();
        for (var index = 0; index < report.changes().size(); index++) {
            pages.put(CHANGES_TABLE, "change-%04d".formatted(index + 1), report.changes().get(index).toFields());
        }
        for (var index = 0; index < report.gapReports().size(); index++) {
            pages.put(GAP_REPORTS_TABLE, "gap-%04d".formatted(index + 1), report.gapReports().get(index).toFields());
        }
        pages.put(DREAM_TABLE, REPORT_KEY, report.toFields());
    }

    public Optional<Candidate> read() {
        if (!waits()) {
            return Optional.empty();
        }
        try {
            var pages = new HtmlStore(candidateRoot());
            var header = pages.get(DREAM_TABLE, REPORT_KEY);
            if (header.isEmpty()) {
                return Optional.empty();
            }
            var changes = pages.list(CHANGES_TABLE).stream()
                    .map(entry -> MemoryChange.fromFields(entry.fields()))
                    .toList();
            var gapReports = pages.list(GAP_REPORTS_TABLE).stream()
                    .map(entry -> Improvement.fromFields(entry.fields()))
                    .toList();
            var report = DreamReport.fromFields(header.get().fields(), changes, gapReports);
            return Optional.of(new Candidate(new EpisodicMemoryStore(candidateRoot()).allEpisodes(), report));
        } catch (IllegalArgumentException | IllegalStateException | UncheckedIOException e) {
            Log.warning("unreadable dream in " + candidateRoot() + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    public boolean discard() {
        var candidateRoot = candidateRoot();
        if (!Files.exists(candidateRoot)) {
            return false;
        }
        var waited = waits();
        try (var files = Files.walk(candidateRoot)) {
            files.sorted(Comparator.reverseOrder()).forEach(CandidateStore::delete);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return waited;
    }

    /// Keeps the memories as they were before an adoption, in a database named by the time
    /// of the adoption. Never removed by this component.
    public Path backup(List<Episode> memories) {
        var name = BACKUP_SUFFIX + BACKUP_FORMAT.format(Instant.now());
        var backupRoot = sibling(name);
        for (var counter = 2; Files.exists(backupRoot); counter++) {
            backupRoot = sibling(name + "-" + counter);
        }
        var backup = new EpisodicMemoryStore(backupRoot);
        memories.forEach(backup::store);
        return backupRoot;
    }

    static void delete(Path path) {
        try {
            Files.delete(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
