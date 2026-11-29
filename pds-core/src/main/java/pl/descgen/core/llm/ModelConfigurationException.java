package pl.descgen.core.llm;

import pl.descgen.core.common.DomainException;

/** No usable model for a stage: none configured, unknown name, or a missing capability. */
public final class ModelConfigurationException extends DomainException {

    private static final long serialVersionUID = 1L;

    public ModelConfigurationException(String code, String message) {
        super(code, message);
    }
}
