package pl.descgen.core.product;

/**
 * What a fact describes. A screen protector photographed on a phone yields PRODUCT facts about the
 * glass and CONTEXT facts about the phone; CONTEXT facts are dropped by the merge.
 */
public enum FactSubject {
    PRODUCT,
    CONTEXT
}
