package pl.descgen.core.product;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic merge of facts extracted from many sources.
 *
 * <ul>
 *   <li>CONTEXT facts are dropped.</li>
 *   <li>Equal values (after {@link ValueNormalizer}) collapse into one fact with all provenance.</li>
 *   <li>Multi-valued keys are unioned; a value given by only one supplier, when others also gave
 *       that key, is flagged.</li>
 *   <li>A single text value beats differing image values ({@code TEXT_OVER_IMAGE}).</li>
 *   <li>Otherwise the unique highest supplier priority wins; with no unique winner the key stays
 *       empty and a warning is raised.</li>
 * </ul>
 */
public final class FactMerger {

    private static final double AGREEMENT_BONUS = 0.1;

    public MergeResult merge(List<ExtractedFact> extracted, SupplierPriorities priorities) {
        Map<String, List<ExtractedFact>> byKey = new TreeMap<>();
        int dropped = 0;
        for (ExtractedFact fact : extracted) {
            if (fact.subject() == FactSubject.CONTEXT) {
                dropped++;
                continue;
            }
            byKey.computeIfAbsent(fact.key(), k -> new ArrayList<>()).add(fact);
        }
        List<Fact> facts = new ArrayList<>();
        List<Conflict> conflicts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Map.Entry<String, List<ExtractedFact>> entry : byKey.entrySet()) {
            if (FactKeys.isMultiValued(entry.getKey())) {
                facts.add(mergeMulti(entry.getKey(), entry.getValue(), warnings));
            } else {
                mergeSingle(entry.getKey(), entry.getValue(), priorities, facts, conflicts, warnings);
            }
        }
        return new MergeResult(facts, conflicts, warnings, dropped);
    }

    private static Fact mergeMulti(String key, List<ExtractedFact> group, List<String> warnings) {
        Map<String, Candidate> values = groupByValue(group);
        Set<String> allSuppliers = new LinkedHashSet<>();
        group.forEach(f -> allSuppliers.add(f.provenance().supplierId()));
        List<String> display = new ArrayList<>();
        List<Provenance> provenance = new ArrayList<>();
        double confidence = 0.0;
        for (Candidate candidate : values.values()) {
            display.add(candidate.displayWithUnit());
            provenance.addAll(candidate.provenance);
            confidence = Math.max(confidence, candidate.boostedConfidence());
            Set<String> suppliers = candidate.suppliers();
            if (allSuppliers.size() > 1 && suppliers.size() == 1) {
                warnings.add(key + ": '" + candidate.display + "' only from supplier "
                        + suppliers.iterator().next());
            }
        }
        return new Fact(key, display, null, provenance, confidence);
    }

    private static void mergeSingle(String key, List<ExtractedFact> group, SupplierPriorities priorities,
            List<Fact> facts, List<Conflict> conflicts, List<String> warnings) {
        Map<String, Candidate> candidates = groupByValue(group);
        if (candidates.size() == 1) {
            facts.add(candidates.values().iterator().next().toFact(key));
            return;
        }
        List<Candidate> all = new ArrayList<>(candidates.values());
        List<Candidate> textBacked = all.stream().filter(Candidate::textBacked).toList();
        if (textBacked.size() == 1) {
            Candidate winner = textBacked.get(0);
            facts.add(winner.toFact(key));
            conflicts.add(conflict(key, all, winner, Conflict.Resolution.TEXT_OVER_IMAGE));
            warnings.add(key + ": images suggest a different value than the text ('" + winner.display + "' kept)");
            return;
        }
        List<Candidate> pool = textBacked.isEmpty() ? all : textBacked;
        Candidate winner = uniqueTopPriority(pool, priorities);
        if (winner != null) {
            facts.add(winner.toFact(key));
            conflicts.add(conflict(key, all, winner, Conflict.Resolution.SUPPLIER_PRIORITY));
            return;
        }
        conflicts.add(conflict(key, all, null, Conflict.Resolution.UNRESOLVED));
        StringBuilder message = new StringBuilder(key).append(": conflicting values, left empty (");
        for (int i = 0; i < all.size(); i++) {
            Candidate c = all.get(i);
            message.append(i == 0 ? "" : "; ").append('\'').append(c.display).append("' from ")
                    .append(String.join(", ", c.suppliers()));
        }
        warnings.add(message.append(')').toString());
    }

    private static @Nullable Candidate uniqueTopPriority(List<Candidate> pool, SupplierPriorities priorities) {
        List<Candidate> sorted = new ArrayList<>(pool);
        sorted.sort(Comparator.comparingInt((Candidate c) -> c.priority(priorities)).reversed());
        if (sorted.size() > 1 && sorted.get(0).priority(priorities) == sorted.get(1).priority(priorities)) {
            return null;
        }
        return sorted.get(0);
    }

    private static Conflict conflict(String key, List<Candidate> all, @Nullable Candidate winner,
            Conflict.Resolution resolution) {
        List<Conflict.CandidateValue> values = all.stream()
                .map(c -> new Conflict.CandidateValue(c.display, c.unit, c.provenance))
                .toList();
        return new Conflict(key, values, winner == null ? null : winner.display, resolution);
    }

    private static Map<String, Candidate> groupByValue(List<ExtractedFact> group) {
        Map<String, Candidate> byValue = new LinkedHashMap<>();
        for (ExtractedFact f : group) {
            String normalized = ValueNormalizer.normalize(f.key(), f.value(), f.unit());
            byValue.computeIfAbsent(normalized, n -> new Candidate(f.value(), f.unit())).add(f);
        }
        return byValue;
    }

    /** Mutable accumulator for one distinct value. */
    private static final class Candidate {
        private final String display;
        private final @Nullable String unit;
        private final List<Provenance> provenance = new ArrayList<>();
        private double confidence;

        Candidate(String display, @Nullable String unit) {
            this.display = display;
            this.unit = unit;
        }

        void add(ExtractedFact fact) {
            provenance.add(fact.provenance());
            confidence = Math.max(confidence, fact.confidence());
        }

        boolean textBacked() {
            return provenance.stream().anyMatch(p -> p.field().isText());
        }

        Set<String> suppliers() {
            Set<String> out = new LinkedHashSet<>();
            provenance.forEach(p -> out.add(p.supplierId()));
            return out;
        }

        int priority(SupplierPriorities priorities) {
            return suppliers().stream().mapToInt(priorities::of).max().orElse(0);
        }

        /** Agreement between suppliers raises confidence, capped at 1.0. */
        double boostedConfidence() {
            return Math.min(1.0, confidence + AGREEMENT_BONUS * (suppliers().size() - 1));
        }

        /** List facts carry no unit of their own, so each value keeps its unit in its text. */
        String displayWithUnit() {
            return unit == null || unit.isBlank() ? display : display + " " + unit;
        }

        Fact toFact(String key) {
            return new Fact(key, List.of(display), unit, provenance, boostedConfidence());
        }
    }
}
