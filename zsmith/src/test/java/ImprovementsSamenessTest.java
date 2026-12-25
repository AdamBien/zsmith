import static airhacks.zsmith.improvements.Requirement.Rn.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.improvements.Requirement;
import airhacks.zsmith.improvements.boundary.ImprovementLog;
import airhacks.zsmith.improvements.entity.ArtifactKind;
import airhacks.zsmith.improvements.entity.Improvement;

/// Traces improvements spec R2.1, R2.2, R2.3, R2.4, R2.5 — see src/main/java/airhacks/zsmith/improvements/package-info.java

record Case(Requirement.Rn req, String description, Improvement second, boolean laterSession, boolean expectedRecorded) {}

static final String GAP = "says nothing about which language to answer in";
static final Improvement FIRST = new Improvement(ArtifactKind.prompt, "system", GAP, "the user wrote in German", "",
        "2026-10-01T12:00:00Z");

void main() throws IOException {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    var cases = List.of(
            new Case(R2_1, "the same gap again", reported(ArtifactKind.prompt, "system", GAP, "the user wrote in German", ""),
                    false, false),
            new Case(R2_2, "the same gap from another trigger",
                    reported(ArtifactKind.prompt, "system", GAP, "the user wrote in French", ""), false, false),
            new Case(R2_2, "the same gap with a suggestion",
                    reported(ArtifactKind.prompt, "system", GAP, "the user wrote in German", "state the language"), false, false),
            new Case(R2_2, "the same gap at another time", new Improvement(ArtifactKind.prompt, "system", GAP,
                    "the user wrote in German", "", "2026-10-02T08:00:00Z"), false, false),
            new Case(R2_2, "an observation differing in case",
                    reported(ArtifactKind.prompt, "system", GAP.toUpperCase(), "the user wrote in German", ""), false, true),
            new Case(R2_2, "an observation differing in trailing whitespace",
                    reported(ArtifactKind.prompt, "system", GAP + " ", "the user wrote in German", ""), false, true),
            new Case(R2_2, "the same observation about another name",
                    reported(ArtifactKind.prompt, "orchestrator", GAP, "the user wrote in German", ""), false, true),
            new Case(R2_2, "the same observation about another artifact kind",
                    reported(ArtifactKind.skill, "system", GAP, "the user wrote in German", ""), false, true),
            new Case(R2_3, "the same gap in a later session",
                    reported(ArtifactKind.prompt, "system", GAP, "the user wrote in Polish", ""), true, false),
            new Case(R2_3, "a new gap in a later session",
                    reported(ArtifactKind.prompt, "system", "says nothing about tone", "the user wrote in Polish", ""), true, true));

    var base = Files.createTempDirectory("zunit-improvements-sameness");
    try {
        for (var c : cases) {
            var databaseRoot = Files.createTempDirectory(base, "db");
            var log = new ImprovementLog(databaseRoot);
            log.report(FIRST);
            if (c.laterSession()) {
                log = new ImprovementLog(databaseRoot);
            }

            var recorded = log.report(c.second());

            assert recorded == c.expectedRecorded() : "%s — %s — %s: expected recorded=%s but got %s"
                    .formatted(c.req(), c.req().statement(), c.description(), c.expectedRecorded(), recorded);
            var kept = new ImprovementLog(databaseRoot).all();
            var expectedCount = c.expectedRecorded() ? 2 : 1;
            assert kept.size() == expectedCount : "%s — %s — %s: expected %d kept reports but got %s"
                    .formatted(c.req(), c.req().statement(), c.description(), expectedCount, kept);
            assert kept.contains(FIRST) : "%s — %s — %s: expected the first report kept unchanged but got %s"
                    .formatted(c.req(), c.req().statement(), c.description(), kept);
        }
        addsTheRunsAGapWasMetIn(Files.createTempDirectory(base, "db"));
        keepsRunsAddedByAnotherSession(Files.createTempDirectory(base, "db"));
        keepsEveryRunOfConcurrentSessions(Files.createTempDirectory(base, "db"));
        leavesPagesAloneThatWereEditedAway(Files.createTempDirectory(base, "db"));
    } finally {
        deleteRecursively(base);
    }
}

void addsTheRunsAGapWasMetIn(Path databaseRoot) throws IOException {
    new ImprovementLog(databaseRoot).report(FIRST.metIn(List.of("run-1")));
    var page = onlyPage(databaseRoot);
    // what a reader notes on the page is theirs
    Files.writeString(page, Files.readString(page).replace("  </dl>", "    <dt>note</dt>\n    <dd>ask Duke</dd>\n  </dl>"));

    var log = new ImprovementLog(databaseRoot);
    var again = reported(ArtifactKind.prompt, "system", GAP, "the user wrote in French", "state the language");
    List.of("run-2", "run-1", "run-2").forEach(run -> log.report(again.metIn(List.of(run))));
    log.report(again);

    var expected = List.of(FIRST.metIn(List.of("run-1", "run-2")));
    assert expected.equals(log.all()) : "%s — %s — met in 2 runs: expected %s but got %s"
            .formatted(R2_4, R2_4.statement(), expected, log.all());
    var kept = new ImprovementLog(databaseRoot).all();
    assert expected.equals(kept) : "%s — %s — read in a later session: expected %s but got %s"
            .formatted(R2_4, R2_4.statement(), expected, kept);
    assert Files.readString(page).contains("ask Duke") : "%s — %s — a note on the page got lost"
            .formatted(R2_4, R2_4.statement());
}

void keepsRunsAddedByAnotherSession(Path databaseRoot) {
    new ImprovementLog(databaseRoot).report(FIRST.metIn(List.of("run-1")));
    var one = new ImprovementLog(databaseRoot);
    var other = new ImprovementLog(databaseRoot);
    one.report(FIRST.metIn(List.of("run-2")));
    other.report(FIRST.metIn(List.of("run-3")));

    var runs = new ImprovementLog(databaseRoot).all().getFirst().runs();
    assert runs.equals(List.of("run-1", "run-2", "run-3")) : "%s — %s — two open sessions: got the runs %s"
            .formatted(R2_4, R2_4.statement(), runs);
}

void keepsEveryRunOfConcurrentSessions(Path databaseRoot) {
    var log = new ImprovementLog(databaseRoot);
    IntStream.range(0, 40).parallel().forEach(run -> log.report(FIRST.metIn(List.of("run-" + run))));

    var kept = new ImprovementLog(databaseRoot).all();
    assert kept.size() == 1 && kept.getFirst().runs().size() == 40
            : "%s — %s — 40 runs at once: expected one report naming all of them but got %s"
                    .formatted(R2_4, R2_4.statement(), kept);
}

void leavesPagesAloneThatWereEditedAway(Path databaseRoot) throws IOException {
    var log = new ImprovementLog(databaseRoot);
    log.report(FIRST);
    var page = onlyPage(databaseRoot);

    var torn = "<html><body><dl><dt>observation</dt>";
    Files.writeString(page, torn);
    var recorded = log.report(FIRST.metIn(List.of("run-1")));
    assert !recorded && torn.equals(Files.readString(page)) : "%s — %s — a torn page: got recorded=%s and %s"
            .formatted(R2_5, R2_5.statement(), recorded, Files.readString(page));

    Files.delete(page);
    recorded = log.report(FIRST.metIn(List.of("run-2")));
    assert !recorded && !Files.exists(page) : "%s — %s — a removed page: got recorded=%s"
            .formatted(R2_5, R2_5.statement(), recorded);
}

static Path onlyPage(Path databaseRoot) {
    return databaseRoot.resolve("improvements").resolve("2026-10-01-120000.html");
}

static Improvement reported(ArtifactKind artifact, String name, String observation, String trigger, String suggestion) {
    return Improvement.of(artifact, name, observation, trigger, suggestion);
}

static void deleteRecursively(Path directory) throws IOException {
    try (var files = Files.walk(directory)) {
        files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    }
}
