import static airhacks.zsmith.decider.Requirement.Rn.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.boundary.Decider;
import airhacks.zsmith.decider.entity.Question;

/// Traces decider spec R6.1, R6.2, R6.3 — see src/main/java/airhacks/zsmith/decider/package-info.java
/// The process that ends is src/test/java/decider/DecideThenEnd.java; its provider logs each decision and its release.

static final String RESPONSE = """
        {"model": "strands-decider-test", "answers": {"urgent": {"type": "noul", "noul": 0.9966}},
         "usage": {"input_tokens": 238, "output_tokens": 3}, "latency_ms": 412.5}""";

void main() throws Exception {
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());

    var applied = new AtomicInteger();
    var decider = Decider.of(request -> {
        applied.incrementAndGet();
        return RESPONSE;
    });
    decider.checkAvailability();
    decider.tool();
    assert applied.get() == 0 : "%s — %s: expected the provider untouched before the first decision but it was called %d times"
            .formatted(R6_1, R6_1.statement(), applied.get());

    decider.decide("first", Question.noul("urgent", "Urgent?"));
    decider.tool().execute(new airhacks.zsmith.json.JSONObject("""
            {"state": "second", "questions": [{"name": "urgent", "type": "noul", "instructions": "Urgent?"}]}"""));
    assert applied.get() == 2 && Decider.configured() == Decider.configured()
            : "%s — %s: expected both decisions at the one provider, and one configured decider, but the provider saw %d"
                    .formatted(R6_2, R6_2.statement(), applied.get());

    var log = Files.createTempFile("zunit-decider", ".log");
    try {
        var process = new ProcessBuilder("java", "--source", "25", "--class-path", classpath(),
                Path.of("src/test/java/decider/DecideThenEnd.java").toAbsolutePath().toString(), log.toString())
                .inheritIO()
                .start();
        assert process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0
                : "%s — %s: expected the deciding process to end".formatted(R6_3, R6_3.statement());
        var entries = Files.readAllLines(log);
        assert List.of("decided", "released").equals(entries)
                : "%s — %s: expected the provider released after its decision but the log shows %s"
                        .formatted(R6_3, R6_3.statement(), entries);
    } finally {
        Files.deleteIfExists(log);
    }
}

static String classpath() {
    return Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(entry -> Path.of(entry).toAbsolutePath().toString())
            .collect(Collectors.joining(File.pathSeparator));
}
