package airhacks.zsmith.lightmetal.control;

import static airhacks.zsmith.Concern.Kind.EXTERNAL_SYSTEM;

import java.util.Optional;
import java.util.ServiceLoader;
import java.util.function.Function;

import airhacks.zsmith.Concern;
import airhacks.zsmith.logging.control.Log;

/// Finds lightmetal's in-process decision provider: a `Function<String, String>` taking a
/// Strands Decider request and answering its response, both as JSON text. Found by type
/// name, so nothing compiles against lightmetal and an unrelated `Function` provider on
/// the classpath is never mistaken for it.
@Concern(EXTERNAL_SYSTEM)
public interface LightMetalDecisions {

    String PROVIDER_TYPE = "lm.decision.boundary.LightMetalDecision";

    @SuppressWarnings("unchecked")
    static Optional<Function<String, String>> lookup() {
        return ServiceLoader.load(Function.class).stream()
                .filter(provider -> PROVIDER_TYPE.equals(provider.type().getName()))
                .findFirst()
                .map(provider -> {
                    Log.agent("lightmetal decision provider discovered: " + provider.type().getName());
                    return (Function<String, String>) provider.get();
                });
    }
}
