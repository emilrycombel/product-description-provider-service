package pl.descgen.core.template;

/** How a description request uses collection templates. */
public enum TemplateMode {
    /** Use a matching template; otherwise generate and create one. */
    AUTO,
    /** Generate and replace the collection's template. */
    FORCE_NEW,
    /** Neither use nor create templates. */
    NONE
}
