package pl.descgen.core.llm;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** The places the service calls a model. Each can have its own default model. */
public enum LlmStage {
    EXTRACTION,
    VISION,
    CATEGORY,
    DESCRIPTION,
    POLISH;

    /** Stage whose default is used when this one has none. */
    public Optional<LlmStage> fallback() {
        return switch (this) {
            case VISION, CATEGORY -> Optional.of(EXTRACTION);
            default -> Optional.empty();
        };
    }

    public Set<Capability> requiredCapabilities() {
        return this == VISION ? EnumSet.of(Capability.VISION) : EnumSet.noneOf(Capability.class);
    }
}
