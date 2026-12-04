package pl.descgen.core.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryAssignment;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryRanker;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.CategoryMemory;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;

/**
 * Chooses a leaf category from local candidates. The model may only pick from the list; low
 * confidence leaves the category empty for a person to set.
 */
public final class CategoryAssigner {

    static final int CANDIDATES = 25;
    /** Extra places for accessories filed under their device ("PS5 &gt; Akcesoria"). */
    static final int DEVICE_CANDIDATES = 10;
    static final double MIN_CONFIDENCE = 0.5;

    private final CategoryRepository categories;
    private final CategoryMemory memory;
    private final LlmGateway llm;

    public CategoryAssigner(CategoryRepository categories, CategoryMemory memory, LlmGateway llm) {
        this.categories = categories;
        this.memory = memory;
        this.llm = llm;
    }

    /** Validates a caller-chosen category. */
    public CategoryAssignment manual(CategoryId id) {
        Category category = categories.find(id)
                .orElseThrow(() -> new InvalidInputException("UNKNOWN_CATEGORY", "unknown category " + id));
        if (!category.assignable()) {
            throw new InvalidInputException("CATEGORY_NOT_ASSIGNABLE",
                    "category " + id + " is not an active leaf category");
        }
        return CategoryAssignment.manual(id);
    }

    public CategoryAssignment assign(ProductIdentity identity, List<Fact> facts, String bestTitle,
            String systemPrompt, ResolvedModel model) {
        List<Category> leaves = categories.assignableLeaves();
        List<Category> candidates = new ArrayList<>(CategoryRanker.rank(identity.searchText(),
                identity.productType() + " " + bestTitle, leaves, CANDIDATES));
        // after what the product is: the accessory branches of the devices it fits
        byCompatibleDevice(facts, leaves).stream().filter(c -> !candidates.contains(c)).forEach(candidates::add);
        Optional<Category> remembered = memory.find(identity.memoryKey())
                .flatMap(categories::find)
                .filter(Category::assignable);
        if (remembered.isPresent()) {
            candidates.removeIf(c -> c.id().equals(remembered.get().id()));
            candidates.add(0, remembered.get());
        }
        if (candidates.isEmpty()) {
            return CategoryAssignment.unresolved("no matching categories; import the category dump or set one");
        }
        CategoryChoice choice = llm.chooseCategory(identity, facts, candidates, systemPrompt, model);
        CategoryId picked = choice.categoryId();
        if (picked == null || candidates.stream().noneMatch(c -> c.id().equals(picked))) {
            return CategoryAssignment.unresolved("model did not pick a listed candidate: " + choice.reason());
        }
        if (choice.confidence() < MIN_CONFIDENCE) {
            return CategoryAssignment.unresolved("low confidence (" + choice.confidence() + "): " + choice.reason());
        }
        return new CategoryAssignment(picked, choice.reason(), false);
    }

    /**
     * Accessories for consoles, cameras and the like are filed under the device ("Sony PlayStation 5
     * (PS5) &gt; Akcesoria"), not under the accessory type, so the keywords alone miss them.
     */
    private static List<Category> byCompatibleDevice(List<Fact> facts, List<Category> leaves) {
        String devices = facts.stream()
                .filter(f -> FactKeys.COMPATIBLE_MODELS.equals(f.key()))
                .flatMap(f -> f.values().stream())
                .collect(Collectors.joining(" "));
        if (devices.isBlank()) {
            return List.of();
        }
        return CategoryRanker.rank(devices + " akcesoria", "", leaves, DEVICE_CANDIDATES);
    }

    public void remember(ProductIdentity identity, CategoryId categoryId) {
        memory.remember(identity.memoryKey(), categoryId);
    }
}
