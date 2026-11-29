package pl.descgen.core.description;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Product safety information (GPSR), kept apart from the marketing description.
 *
 * @param confirmedWarnings    warnings from the product's documentation or labels
 * @param suggestedPrecautions precautions proposed by the model, to be reviewed
 * @param safetyInformationPl  plain-text safety text in Polish, one warning per line
 * @param manufacturer         manufacturer, only if present in the data
 * @param responsiblePersonEu  EU responsible person, only if present in the data
 * @param verificationStatus   how far the text can be trusted
 */
public record Gpsr(List<String> confirmedWarnings, List<String> suggestedPrecautions, String safetyInformationPl,
        @Nullable Party manufacturer, @Nullable Party responsiblePersonEu, VerificationStatus verificationStatus) {

    /** Trust level of the safety text. */
    public enum VerificationStatus {
        SOURCE_BASED,
        REQUIRES_REVIEW,
        INSUFFICIENT_DATA
    }

    /**
     * A company named in GPSR data, copied from the input, never invented.
     *
     * @param name    company name
     * @param address postal address
     * @param contact e-mail, phone or URL
     */
    public record Party(String name, @Nullable String address, @Nullable String contact) {
    }

    public Gpsr {
        confirmedWarnings = List.copyOf(confirmedWarnings);
        suggestedPrecautions = List.copyOf(suggestedPrecautions);
    }
}
