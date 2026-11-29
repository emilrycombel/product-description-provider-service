package pl.descgen.core.llm;

/**
 * A model together with its endpoint: everything an adapter needs to make a call.
 *
 * @param model    the model
 * @param endpoint the endpoint serving it
 */
public record ResolvedModel(LlmModel model, LlmEndpoint endpoint) {

    /** Changes whenever the model or its endpoint is edited; adapters cache clients by it. */
    public String cacheKey() {
        return model.name() + "@" + model.version() + "/" + endpoint.name() + "@" + endpoint.version();
    }
}
