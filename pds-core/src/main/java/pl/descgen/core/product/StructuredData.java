package pl.descgen.core.product;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.llm.LlmStage;

/**
 * One immutable version of a product's structured data.
 *
 * @param id             identifier of this version
 * @param externalId     product
 * @param version        1, 2, 3, ...
 * @param sourceBundleId raw input it was built from
 * @param categoryId     assigned Allegro leaf, null when it needs a person
 * @param facts          merged facts, sorted by key
 * @param conflicts      disagreements between sources
 * @param images         deduplicated images
 * @param warnings       problems for reviewers and the description model
 * @param models         model used per stage
 * @param createdAt      creation time
 */
public record StructuredData(UUID id, ExternalId externalId, int version, UUID sourceBundleId,
        @Nullable CategoryId categoryId, List<Fact> facts, List<Conflict> conflicts, List<ProductImage> images,
        List<String> warnings, Map<LlmStage, String> models, Instant createdAt) {

    public StructuredData {
        facts = List.copyOf(facts);
        conflicts = List.copyOf(conflicts);
        images = List.copyOf(images);
        warnings = List.copyOf(warnings);
        EnumMap<LlmStage, String> copy = new EnumMap<>(LlmStage.class);
        copy.putAll(models);
        models = Map.copyOf(copy);
    }

    public Optional<Fact> fact(String key) {
        return facts.stream().filter(f -> f.key().equals(key)).findFirst();
    }

    public Optional<String> firstValue(String key) {
        return fact(key).map(Fact::firstValue);
    }

    public List<String> values(String key) {
        return fact(key).map(Fact::values).orElse(List.of());
    }

    public Optional<ProductImage> image(String imageId) {
        return images.stream().filter(i -> i.id().equals(imageId)).findFirst();
    }

    public boolean needsCategory() {
        return categoryId == null;
    }

    /** Hash of everything a description depends on: facts and category. */
    public String contentHash() {
        StringBuilder canonical = new StringBuilder();
        canonical.append("category=").append(categoryId == null ? "" : categoryId.value()).append('\n');
        for (Fact f : facts) {
            canonical.append(f.key()).append('=').append(String.join("\u001f", f.values()))
                    .append(f.unit() == null ? "" : "|" + f.unit()).append('\n');
        }
        return "sha256:" + Hashing.sha256Hex(canonical.toString());
    }

    /** A copy with another category, as a new version. */
    public StructuredData withCategory(UUID newId, int newVersion, CategoryId newCategory, Instant now) {
        return new StructuredData(newId, externalId, newVersion, sourceBundleId, newCategory, facts, conflicts,
                images, warnings, models, now);
    }

    /** A copy with other facts, as a new version. */
    public StructuredData withFacts(UUID newId, int newVersion, List<Fact> newFacts, Instant now) {
        return new StructuredData(newId, externalId, newVersion, sourceBundleId, categoryId, newFacts, conflicts,
                images, warnings, models, now);
    }
}
