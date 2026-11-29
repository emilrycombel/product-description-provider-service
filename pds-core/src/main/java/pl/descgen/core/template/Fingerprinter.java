package pl.descgen.core.template;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.StructuredData;

/**
 * Collection fingerprint: hash of the facts that are not variant keys, plus category, prompt
 * version and language. Products without category, product type and brand never share a template, so sparse
 * unrelated products cannot collide.
 */
public final class Fingerprinter {

    private static final int CANONICAL_CAPACITY = 512;

    public Optional<String> fingerprint(StructuredData data, Set<String> variantKeys, UUID promptVersionId,
            String language) {
        CategoryId category = data.categoryId();
        if (category == null || data.fact(FactKeys.PRODUCT_TYPE).isEmpty() || data.fact(FactKeys.BRAND).isEmpty()) {
            return Optional.empty();
        }
        StringBuilder canonical = new StringBuilder(CANONICAL_CAPACITY)
                .append("category=").append(category.value())
                .append("\nprompt=").append(promptVersionId)
                .append("\nlanguage=").append(language).append('\n');
        for (Fact fact : data.facts()) {
            if (variantKeys.contains(fact.key()) || VariantKeys.ALWAYS_EXCLUDED.contains(fact.key())) {
                continue;
            }
            canonical.append(fact.key()).append('=').append(String.join("\u001f", fact.values()))
                    .append(fact.unit() == null ? "" : "|" + fact.unit()).append('\n');
        }
        return Optional.of("sha256:" + Hashing.sha256Hex(canonical.toString()));
    }
}
