package airhacks.zsmith.decider.control;

import java.util.Optional;

import airhacks.zsmith.configuration.control.ZCfg;

/// The decider model this process is configured for. Configuring one is also the signal
/// that the reasoning loop runs on the configured provider rather than on lightmetal chat.
public interface DeciderModel {

    String MODEL_PROPERTY = "lightmetal.decider.model";

    static Optional<String> configured() {
        var value = ZCfg.string(MODEL_PROPERTY);
        return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value);
    }
}
