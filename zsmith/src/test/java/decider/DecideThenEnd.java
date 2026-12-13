import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.boundary.Decider;
import airhacks.zsmith.decider.entity.Question;

/// A process that makes one decision and ends without releasing the provider, for the
/// decider BC's R6.3. Not a test itself — launched by DeciderLifecycleTest.java.
///
/// Usage: java --source 25 --class-path <zsmith.jar> DecideThenEnd.java <log file>

/// A decision provider that logs each decision and its release.
record LoggingProvider(Path log) implements Function<String, String>, AutoCloseable {

    @Override
    public String apply(String request) {
        entry("decided");
        return """
                {"model": "strands-decider-test", "answers": {"urgent": {"type": "noul", "noul": 0.9966}},
                 "usage": {"input_tokens": 238, "output_tokens": 3}, "latency_ms": 412.5}""";
    }

    @Override
    public void close() {
        entry("released");
    }

    void entry(String entry) {
        try {
            Files.writeString(this.log, entry + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

void main(String[] args) {
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());
    Decider.of(new LoggingProvider(Path.of(args[0]))).decide("Help!", Question.noul("urgent", "Urgent?"));
}
