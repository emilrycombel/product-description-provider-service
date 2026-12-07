package pl.descgen.core.testing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionSummary;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.out.CategoryMemory;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.DescriptionRepository;
import pl.descgen.core.port.out.GalleryUrlRepository;
import pl.descgen.core.port.out.LlmEndpointRepository;
import pl.descgen.core.port.out.LlmModelRepository;
import pl.descgen.core.port.out.ProductRepository;
import pl.descgen.core.port.out.PromptRepository;
import pl.descgen.core.port.out.SourceBundleRepository;
import pl.descgen.core.port.out.StageDefaultRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.port.out.TemplateRepository;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.template.CollectionTemplate;

/** In-memory implementations of the repository ports, for unit tests here and in other modules. */
@SuppressWarnings("PMD.MissingStaticMethodInNonInstantiatableClass") // a namespace for the nested fakes
public final class InMemoryRepositories {

    private InMemoryRepositories() {
    }

    /** Products. */
    public static final class Products implements ProductRepository {
        public final Set<ExternalId> ids = new HashSet<>();

        @Override
        public void ensureExists(ExternalId externalId, Instant now) {
            ids.add(externalId);
        }

        @Override
        public boolean exists(ExternalId externalId) {
            return ids.contains(externalId);
        }
    }

    /** Source bundles. */
    public static final class Bundles implements SourceBundleRepository {
        public final Map<UUID, List<SourceBundle>> saved = new HashMap<>();

        @Override
        public void save(UUID id, ExternalId externalId, List<SourceBundle> sources, String requestHash,
                Instant receivedAt) {
            saved.put(id, List.copyOf(sources));
        }

        @Override
        public List<SourceBundle> find(UUID id) {
            return saved.getOrDefault(id, List.of());
        }
    }

    /** Structured data versions. */
    public static final class Structured implements StructuredDataRepository {
        public final List<StructuredData> all = new ArrayList<>();

        @Override
        public int nextVersion(ExternalId externalId) {
            return all.stream().filter(d -> d.externalId().equals(externalId))
                    .mapToInt(StructuredData::version).max().orElse(0) + 1;
        }

        @Override
        public void save(StructuredData data) {
            if (findVersion(data.externalId(), data.version()).isPresent()) {
                throw new ConflictException("VERSION_CLASH", "version exists", null);
            }
            all.add(data);
        }

        @Override
        public Optional<StructuredData> findLatest(ExternalId externalId) {
            return all.stream().filter(d -> d.externalId().equals(externalId))
                    .max(Comparator.comparingInt(StructuredData::version));
        }

        @Override
        public Optional<StructuredData> findVersion(ExternalId externalId, int version) {
            return all.stream().filter(d -> d.externalId().equals(externalId) && d.version() == version).findFirst();
        }

        @Override
        public Optional<StructuredData> findById(UUID id) {
            return all.stream().filter(d -> d.id().equals(id)).findFirst();
        }

        @Override
        public List<StructuredDataSummary> versions(ExternalId externalId) {
            return all.stream().filter(d -> d.externalId().equals(externalId))
                    .sorted(Comparator.comparingInt(StructuredData::version).reversed())
                    .map(StructuredDataSummary::of).toList();
        }
    }

    /** Description versions. */
    public static final class Descriptions implements DescriptionRepository {
        public final List<Description> all = new ArrayList<>();

        @Override
        public int nextVersion(ExternalId externalId) {
            return all.stream().filter(d -> d.externalId().equals(externalId))
                    .mapToInt(Description::version).max().orElse(0) + 1;
        }

        @Override
        public void save(Description description) {
            if (findVersion(description.externalId(), description.version()).isPresent()) {
                throw new ConflictException("VERSION_CLASH", "version exists", null);
            }
            all.add(description);
        }

        @Override
        public Optional<Description> findLatest(ExternalId externalId) {
            return all.stream().filter(d -> d.externalId().equals(externalId))
                    .max(Comparator.comparingInt(Description::version));
        }

        @Override
        public Optional<Description> findVersion(ExternalId externalId, int version) {
            return all.stream().filter(d -> d.externalId().equals(externalId) && d.version() == version).findFirst();
        }

        @Override
        public List<DescriptionSummary> versions(ExternalId externalId) {
            return all.stream().filter(d -> d.externalId().equals(externalId))
                    .sorted(Comparator.comparingInt(Description::version).reversed())
                    .map(DescriptionSummary::of).toList();
        }
    }

    /** Gallery URLs. */
    public static final class Galleries implements GalleryUrlRepository {
        public final Map<ExternalId, Map<String, String>> urls = new HashMap<>();

        @Override
        public void set(ExternalId externalId, String imageId, String galleryUrl) {
            urls.computeIfAbsent(externalId, k -> new LinkedHashMap<>()).put(imageId, galleryUrl);
        }

        @Override
        public Map<String, String> findAll(ExternalId externalId) {
            return Map.copyOf(urls.getOrDefault(externalId, Map.of()));
        }

        @Override
        public void replaceAll(ExternalId externalId, Map<String, String> galleryUrls) {
            urls.put(externalId, new LinkedHashMap<>(galleryUrls));
        }
    }

    /** Templates. */
    public static final class Templates implements TemplateRepository {
        public final Map<UUID, CollectionTemplate> byId = new LinkedHashMap<>();

        @Override
        public Optional<CollectionTemplate> findActive(String fingerprint) {
            return byId.values().stream().filter(t -> t.fingerprint().equals(fingerprint) && !t.retired())
                    .max(Comparator.comparingInt(CollectionTemplate::version));
        }

        @Override
        public int nextVersion(String fingerprint) {
            return byId.values().stream().filter(t -> t.fingerprint().equals(fingerprint))
                    .mapToInt(CollectionTemplate::version).max().orElse(0) + 1;
        }

        @Override
        public void save(CollectionTemplate template) {
            byId.put(template.id(), template);
        }

        @Override
        public Optional<CollectionTemplate> find(UUID id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public List<CollectionTemplate> list(int limit, int offset) {
            return byId.values().stream().skip(offset).limit(limit).toList();
        }
    }

    /** Prompts. */
    public static final class Prompts implements PromptRepository {
        @SuppressWarnings("PMD.AvoidFieldNameMatchingTypeName")
        public final Map<UUID, Prompt> prompts = new LinkedHashMap<>();
        public final List<PromptVersion> versions = new ArrayList<>();
        public final Map<CategoryId, UUID> assignments = new HashMap<>();

        @Override
        public List<Prompt> list() {
            return List.copyOf(prompts.values());
        }

        @Override
        public Optional<Prompt> findByName(String name) {
            return prompts.values().stream().filter(p -> p.name().equals(name)).findFirst();
        }

        @Override
        public Optional<Prompt> findDefault(LlmStage stage) {
            return prompts.values().stream().filter(p -> p.stage() == stage && p.isDefault()).findFirst();
        }

        @Override
        public void save(Prompt prompt) {
            if (prompt.isDefault()) {
                prompts.replaceAll((id, p) -> p.stage() == prompt.stage() && p.isDefault()
                        ? new Prompt(p.id(), p.name(), p.stage(), false)
                        : p);
            }
            prompts.put(prompt.id(), prompt);
        }

        @Override
        public Optional<PromptVersion> latestVersion(UUID promptId) {
            return versions.stream().filter(v -> v.promptId().equals(promptId))
                    .max(Comparator.comparingInt(PromptVersion::version));
        }

        @Override
        public Optional<PromptVersion> findVersion(UUID promptVersionId) {
            return versions.stream().filter(v -> v.id().equals(promptVersionId)).findFirst();
        }

        @Override
        public List<PromptVersion> versions(UUID promptId) {
            return versions.stream().filter(v -> v.promptId().equals(promptId))
                    .sorted(Comparator.comparingInt(PromptVersion::version)).toList();
        }

        @Override
        public void saveVersion(PromptVersion version) {
            if (versions.stream().anyMatch(v -> v.promptId().equals(version.promptId())
                    && v.version() == version.version())) {
                throw new ConflictException("VERSION_CLASH", "prompt version exists", null);
            }
            versions.add(version);
        }

        @Override
        public Optional<Prompt> findAssigned(CategoryId categoryId) {
            return Optional.ofNullable(assignments.get(categoryId)).map(prompts::get);
        }

        @Override
        public void assign(CategoryId categoryId, UUID promptId) {
            assignments.put(categoryId, promptId);
        }

        @Override
        public void unassign(CategoryId categoryId) {
            assignments.remove(categoryId);
        }

        @Override
        public Map<CategoryId, UUID> assignments() {
            return Map.copyOf(assignments);
        }
    }

    /** Category tree; candidate search scores shared lower-case words with the path. */
    public static final class Categories implements CategoryRepository {
        public final Map<CategoryId, Category> byId = new LinkedHashMap<>();
        public final Map<CategoryId, Set<String>> variantKeys = new HashMap<>();

        public Categories add(Category category) {
            byId.put(category.id(), category);
            return this;
        }

        @Override
        public Optional<Category> find(CategoryId id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        @SuppressWarnings("PMD.NullAssignment") // a missing parent ends the walk
        public List<CategoryId> chain(CategoryId id) {
            List<CategoryId> out = new ArrayList<>();
            for (Category current = byId.get(id); current != null && !out.contains(current.id());
                    current = current.parentId() == null ? null : byId.get(current.parentId())) {
                out.add(current.id());
            }
            return out;
        }

        @Override
        public List<Category> assignableLeaves() {
            return byId.values().stream().filter(Category::assignable).toList();
        }

        @Override
        public List<CategoryNode> children(@Nullable CategoryId parent) {
            return byId.values().stream().filter(c -> Objects.equals(c.parentId(), parent))
                    .sorted(Comparator.comparing(Category::name))
                    .map(c -> new CategoryNode(c, (int) byId.values().stream()
                            .filter(x -> c.id().equals(x.parentId())).count()))
                    .toList();
        }

        @Override
        public List<Category> descendants(CategoryId id) {
            List<Category> out = new ArrayList<>();
            for (CategoryNode child : children(id)) {
                out.add(child.category());
                out.addAll(descendants(child.category().id()));
            }
            return out;
        }

        @Override
        public List<Category> all() {
            return byId.values().stream().sorted(Comparator.comparing(Category::path)).toList();
        }

        @Override
        public <T> T exclusively(java.util.function.Supplier<T> work) {
            return work.get();
        }

        @Override
        public void saveAll(List<Category> categories, Instant now) {
            categories.forEach(this::add);
        }

        @Override
        public ImportStats replaceAll(List<Category> categories, Instant now) {
            int inserted = 0;
            int updated = 0;
            Set<CategoryId> seen = new HashSet<>();
            for (Category c : categories) {
                seen.add(c.id());
                Category old = byId.put(c.id(), c);
                if (old == null) {
                    inserted++;
                } else if (!old.equals(c)) {
                    updated++;
                }
            }
            int retired = 0;
            for (Map.Entry<CategoryId, Category> e : byId.entrySet()) {
                Category c = e.getValue();
                if (!seen.contains(e.getKey()) && !c.retired()) {
                    e.setValue(new Category(c.id(), c.parentId(), c.name(), c.path(), c.leaf(), true));
                    retired++;
                }
            }
            return new ImportStats(inserted, updated, retired);
        }

        @Override
        public long count() {
            return byId.size();
        }

        @Override
        public Optional<Set<String>> findVariantKeys(CategoryId id) {
            return Optional.ofNullable(variantKeys.get(id));
        }

        @Override
        public void setVariantKeys(CategoryId id, Set<String> keys) {
            variantKeys.put(id, Set.copyOf(keys));
        }

        @Override
        public void clearVariantKeys(CategoryId id) {
            variantKeys.remove(id);
        }
    }

    /** Category memory. */
    public static final class Memory implements CategoryMemory {
        public final Map<String, CategoryId> remembered = new HashMap<>();

        @Override
        public Optional<CategoryId> find(String identityKey) {
            return Optional.ofNullable(remembered.get(identityKey));
        }

        @Override
        public void remember(String identityKey, CategoryId categoryId) {
            remembered.put(identityKey, categoryId);
        }
    }

    /** Endpoints. */
    public static final class Endpoints implements LlmEndpointRepository {
        public final Map<String, LlmEndpoint> byName = new LinkedHashMap<>();
        /** Runs just before {@link #insertIfAbsent}, to simulate a concurrent write. */
        public Runnable beforeInsert = () -> { };

        @Override
        public Optional<LlmEndpoint> find(String name) {
            return Optional.ofNullable(byName.get(name));
        }

        @Override
        public List<LlmEndpoint> list() {
            return List.copyOf(byName.values());
        }

        @Override
        public void save(LlmEndpoint endpoint) {
            byName.put(endpoint.name(), endpoint);
        }

        @Override
        public boolean insertIfAbsent(LlmEndpoint endpoint) {
            beforeInsert.run();
            return byName.putIfAbsent(endpoint.name(), endpoint) == null;
        }

        @Override
        public void delete(String name) {
            byName.remove(name);
        }
    }

    /** Models. */
    public static final class Models implements LlmModelRepository {
        public final Map<String, LlmModel> byName = new LinkedHashMap<>();

        @Override
        public Optional<LlmModel> find(String name) {
            return Optional.ofNullable(byName.get(name));
        }

        @Override
        public List<LlmModel> list() {
            return List.copyOf(byName.values());
        }

        @Override
        public List<LlmModel> listByEndpoint(String endpointName) {
            return byName.values().stream().filter(m -> m.endpointName().equals(endpointName)).toList();
        }

        @Override
        public void save(LlmModel model) {
            byName.put(model.name(), model);
        }

        @Override
        public boolean insertIfAbsent(LlmModel model) {
            return byName.putIfAbsent(model.name(), model) == null;
        }

        @Override
        public void delete(String name) {
            byName.remove(name);
        }
    }

    /** Stage defaults. */
    public static final class StageDefaults implements StageDefaultRepository {
        public final Map<LlmStage, String> byStage = new EnumMap<>(LlmStage.class);

        @Override
        public Optional<String> find(LlmStage stage) {
            return Optional.ofNullable(byStage.get(stage));
        }

        @Override
        public Map<LlmStage, String> findAll() {
            return Map.copyOf(byStage);
        }

        @Override
        public void set(LlmStage stage, String modelName) {
            byStage.put(stage, modelName);
        }

        @Override
        public boolean setIfAbsent(LlmStage stage, String modelName) {
            return byStage.putIfAbsent(stage, modelName) == null;
        }

        @Override
        public void clear(LlmStage stage) {
            byStage.remove(stage);
        }
    }
}
