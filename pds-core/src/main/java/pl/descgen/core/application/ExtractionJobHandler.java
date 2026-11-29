package pl.descgen.core.application;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryAssignment;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.extraction.AttributeCatalog;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageDeduplicator;
import pl.descgen.core.extraction.ImageReading;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.GalleryUrlRepository;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.ImageFingerprinter;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.port.out.ProductRepository;
import pl.descgen.core.port.out.SourceBundleRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.port.out.SupplierDirectory;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.FactMerger;
import pl.descgen.core.product.MergeResult;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.SourceField;
import pl.descgen.core.product.SourceImage;
import pl.descgen.core.product.StructuredData;

/**
 * The extraction pipeline: store sources, fetch and dedupe images, identify the product, extract
 * facts per source and per image, merge, assign the category, store a new version.
 */
public final class ExtractionJobHandler implements JobHandler {

    static final int MAX_DESCRIPTION_CHARS_FOR_IDENTITY = 300;

    private final ProductRepository products;
    private final SourceBundleRepository bundles;
    private final StructuredDataRepository structured;
    private final GalleryUrlRepository galleries;
    private final ImageFetcher fetcher;
    private final ImageFingerprinter fingerprinter;
    private final LlmGateway llm;
    private final ModelResolver models;
    private final PromptResolver prompts;
    private final CategoryAssigner assigner;
    private final SupplierDirectory suppliers;
    private final IdGenerator ids;
    private final Clock clock;
    private final FactMerger merger = new FactMerger();
    private final ImageDeduplicator deduplicator;

    @SuppressWarnings("PMD.ExcessiveParameterList") // one port per collaborator, wired once at startup
    public ExtractionJobHandler(ProductRepository products, SourceBundleRepository bundles,
            StructuredDataRepository structured, GalleryUrlRepository galleries, ImageFetcher fetcher,
            ImageFingerprinter fingerprinter, LlmGateway llm, ModelResolver models, PromptResolver prompts,
            CategoryAssigner assigner, SupplierDirectory suppliers, IdGenerator ids, Clock clock,
            int maxImageDistance) {
        this.products = products;
        this.bundles = bundles;
        this.structured = structured;
        this.galleries = galleries;
        this.fetcher = fetcher;
        this.fingerprinter = fingerprinter;
        this.llm = llm;
        this.models = models;
        this.prompts = prompts;
        this.assigner = assigner;
        this.suppliers = suppliers;
        this.ids = ids;
        this.clock = clock;
        this.deduplicator = new ImageDeduplicator(maxImageDistance);
    }

    @Override
    public JobType type() {
        return JobType.EXTRACT_STRUCTURED_DATA;
    }

    @Override
    public String handle(Job job) {
        if (!(job.request() instanceof JobRequest.Extraction request)) {
            throw new IllegalArgumentException("not an extraction job: " + job.id());
        }
        ExternalId externalId = Objects.requireNonNull(job.externalId(), "externalId");
        Instant now = clock.instant();
        Map<LlmStage, String> used = new EnumMap<>(LlmStage.class);
        ResolvedModel extraction = models.resolve(LlmStage.EXTRACTION, request.models());
        used.put(LlmStage.EXTRACTION, extraction.model().name());
        CategoryAssignment manual = request.categoryId() == null ? null : assigner.manual(request.categoryId());
        ResolvedModel categoryModel = manual == null ? models.resolve(LlmStage.CATEGORY, request.models()) : null;

        products.ensureExists(externalId, now);
        UUID bundleId = ids.newId();
        bundles.save(bundleId, externalId, request.sources(), job.requestHash(), now);

        List<String> warnings = new ArrayList<>();
        List<ImageDeduplicator.Unique> images = collectImages(request.sources(), warnings);
        ResolvedModel vision = images.isEmpty() ? null : models.resolve(LlmStage.VISION, request.models());

        String extractionPrompt = prompts.resolve(LlmStage.EXTRACTION, null).version().body();
        List<String> titles = titlesFor(request.sources());
        ProductIdentity identity = llm.identifyProduct(titles, extractionPrompt, extraction);

        List<ExtractedFact> facts = new ArrayList<>();
        for (SourceBundle source : request.sources()) {
            if (source.hasText()) {
                facts.addAll(llm.extractTextFacts(source, identity, extractionPrompt, extraction));
            }
        }
        List<ProductImage> productImages = List.of();
        if (vision != null) {
            used.put(LlmStage.VISION, vision.model().name());
            productImages = analyseImages(images, identity, vision, facts);
        }

        MergeResult merged = merger.merge(facts, suppliers.priorities());
        warnings.addAll(merged.warnings());
        List<Fact> finalFacts = withIdentity(merged.facts(), identity);

        CategoryAssignment assignment = manual;
        if (assignment == null) {
            used.put(LlmStage.CATEGORY, Objects.requireNonNull(categoryModel).model().name());
            String categoryPrompt = prompts.resolve(LlmStage.CATEGORY, null).version().body();
            assignment = assigner.assign(identity, finalFacts, titles.get(0), categoryPrompt, categoryModel);
        }
        if (assignment.needsReview()) {
            warnings.add("category needs review: " + assignment.reason());
        }

        // computed against the previous version, written once the new version exists
        Map<String, String> galleryUrls = galleryUrls(externalId, images, productImages);
        int version = structured.nextVersion(externalId);
        structured.save(new StructuredData(ids.newId(), externalId, version, bundleId, assignment.categoryId(),
                finalFacts, merged.conflicts(), productImages, warnings, used, now));
        galleries.replaceAll(externalId, galleryUrls);
        return ResultPaths.structuredData(externalId, version);
    }

    /** Reads every unique image with the vision model; its facts are added to {@code facts}. */
    private List<ProductImage> analyseImages(List<ImageDeduplicator.Unique> images,
            ProductIdentity identity, ResolvedModel vision, List<ExtractedFact> facts) {
        String visionPrompt = prompts.resolve(LlmStage.VISION, null).version().body();
        List<String> attributes = AttributeCatalog.forProductType(identity.productType());
        List<ProductImage> productImages = new ArrayList<>();
        for (int i = 0; i < images.size(); i++) {
            ImageDeduplicator.Unique image = images.get(i);
            String imageId = "img-" + (i + 1);
            ImageReading reading = llm.analyseImage(imageId, image.blob(), image.supplierId(), identity,
                    attributes, visionPrompt, vision);
            facts.addAll(reading.facts());
            productImages.add(new ProductImage(imageId, image.fingerprint().sha256(),
                    image.fingerprint().perceptualHash(), image.fingerprint().width(),
                    image.fingerprint().height(), image.sourceUrls(), image.blob().mediaType(),
                    reading.analysis()));
        }
        return productImages;
    }

    /**
     * Gallery URLs for the new version. Image ids restart at img-1 for every extraction, so old
     * mappings are only carried over to an image with the same content, never by position.
     */
    private Map<String, String> galleryUrls(ExternalId externalId, List<ImageDeduplicator.Unique> images,
            List<ProductImage> productImages) {
        Map<String, String> previousUrls = galleries.findAll(externalId);
        Map<String, String> previousIdBySha = new HashMap<>();
        structured.findLatest(externalId).ifPresent(previous -> previous.images()
                .forEach(image -> previousIdBySha.put(image.sha256(), image.id())));
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < productImages.size(); i++) {
            ProductImage image = productImages.get(i);
            @Nullable String supplied = images.get(i).galleryUrl();
            @Nullable String carried = Optional.ofNullable(previousIdBySha.get(image.sha256()))
                    .map(previousUrls::get).orElse(null);
            @Nullable String url = supplied != null ? supplied : carried;
            if (url != null) {
                out.put(image.id(), url);
            }
        }
        return out;
    }

    private List<ImageDeduplicator.Unique> collectImages(List<SourceBundle> sources, List<String> warnings) {
        List<ImageDeduplicator.Candidate> candidates = new ArrayList<>();
        for (SourceBundle source : sources) {
            for (SourceImage image : source.images()) {
                try {
                    ImageBlob blob = load(image);
                    candidates.add(new ImageDeduplicator.Candidate(blob, fingerprinter.fingerprint(blob), image.url(),
                            image.galleryUrl(), source.supplierId()));
                } catch (InvalidInputException e) {
                    warnings.add("image skipped (" + describe(image.url()) + "): " + e.getMessage());
                }
            }
        }
        return deduplicator.dedupe(candidates);
    }

    private ImageBlob load(SourceImage image) {
        URI url = image.url();
        if (url != null) {
            return fetcher.fetch(url);
        }
        return fetcher.fromBase64(Objects.requireNonNull(image.base64()), Objects.requireNonNull(image.mediaType()));
    }

    private static String describe(@Nullable URI url) {
        return url == null ? "inline image" : url.toString();
    }

    private static List<String> titlesFor(List<SourceBundle> sources) {
        List<String> titles = new ArrayList<>();
        sources.forEach(s -> titles.addAll(s.titles()));
        if (titles.isEmpty()) {
            for (SourceBundle source : sources) {
                for (String text : source.descriptions()) {
                    titles.add(text.length() > MAX_DESCRIPTION_CHARS_FOR_IDENTITY
                            ? text.substring(0, MAX_DESCRIPTION_CHARS_FOR_IDENTITY)
                            : text);
                }
            }
        }
        if (titles.isEmpty()) {
            throw new InvalidInputException("NO_TEXT", "at least one source needs a title or a description");
        }
        return titles;
    }

    /** Adds identity facts the text extraction did not produce, so templates and prompts can rely on them. */
    private static List<Fact> withIdentity(List<Fact> facts, ProductIdentity identity) {
        List<Fact> out = new ArrayList<>(facts);
        addIfMissing(out, FactKeys.PRODUCT_TYPE, identity.productType());
        addIfMissing(out, FactKeys.BRAND, identity.brand());
        addIfMissing(out, FactKeys.SERIES, identity.series());
        out.sort((a, b) -> a.key().compareTo(b.key()));
        return out;
    }

    private static void addIfMissing(List<Fact> facts, String key, @Nullable String value) {
        if (value == null || value.isBlank() || facts.stream().anyMatch(f -> f.key().equals(key))) {
            return;
        }
        facts.add(new Fact(key, List.of(value), null,
                List.of(new Provenance("identity", SourceField.TITLE, null, null, null)), 0.6));
    }
}
