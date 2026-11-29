package pl.descgen.core.llm;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.Names;

/**
 * A named model on an endpoint. Requests and stage defaults refer to models by {@link #name()}.
 *
 * @param name          unique name, e.g. {@code qwen-vision}
 * @param endpointName  endpoint serving it
 * @param remoteModelId id the server knows it by
 * @param parameters    sampling settings
 * @param capabilities  declared capabilities
 * @param version       optimistic version, bumped on every change
 */
public record LlmModel(
        String name,
        String endpointName,
        String remoteModelId,
        ModelParameters parameters,
        Set<Capability> capabilities,
        int version) {

    public LlmModel {
        Names.requireValid("model", name);
        Names.requireValid("endpoint", endpointName);
        Objects.requireNonNull(remoteModelId, "remoteModelId");
        if (remoteModelId.isBlank() || remoteModelId.length() > 256) {
            throw new InvalidInputException("remoteModelId must be 1 to 256 characters");
        }
        Objects.requireNonNull(parameters, "parameters");
        capabilities = capabilities.isEmpty()
                ? Set.of()
                : Set.copyOf(EnumSet.copyOf(capabilities));
    }

    public boolean supports(Set<Capability> required) {
        return capabilities.containsAll(required);
    }

    public LlmModel withVersion(int newVersion) {
        return new LlmModel(name, endpointName, remoteModelId, parameters, capabilities, newVersion);
    }
}
