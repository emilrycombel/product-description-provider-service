package pl.descgen.core.job;

import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.template.TemplateMode;

/**
 * Payload of a job. Records with stable {@code toString()} (lists, enum maps), so the request hash
 * is the SHA-256 of {@code toString()}.
 */
public sealed interface JobRequest
        permits JobRequest.Extraction, JobRequest.GenerateDescription, JobRequest.ImportCategories,
        JobRequest.AuditOffer, JobRequest.OptimizeOffer {

    /**
     * Build structured data from supplier sources.
     *
     * @param sources    supplier sources
     * @param categoryId category chosen by the caller, or null to assign one
     * @param models     model overrides
     */
    record Extraction(List<SourceBundle> sources, @Nullable CategoryId categoryId, ModelSelection models)
            implements JobRequest {

        static final int MAX_SOURCES = 20;

        public Extraction {
            sources = List.copyOf(sources);
            if (sources.isEmpty() || sources.size() > MAX_SOURCES) {
                throw new InvalidInputException("1 to " + MAX_SOURCES + " sources required");
            }
        }
    }

    /**
     * Generate a description.
     *
     * @param structuredDataVersion version to use, or null for the latest
     * @param language              BCP 47 tag
     * @param models                model overrides
     * @param polish                run the polish stage
     * @param templateMode          template usage
     */
    record GenerateDescription(@Nullable Integer structuredDataVersion, String language, ModelSelection models,
            boolean polish, TemplateMode templateMode) implements JobRequest {

        public static final String DEFAULT_LANGUAGE = "pl-PL";

        public GenerateDescription {
            if (!DEFAULT_LANGUAGE.equals(language)) {
                throw new InvalidInputException("UNSUPPORTED_LANGUAGE", "only " + DEFAULT_LANGUAGE + " is supported");
            }
        }
    }

    /**
     * Import a staged Allegro category dump.
     *
     * @param stagedFile reference returned by the file staging port
     */
    record ImportCategories(String stagedFile) implements JobRequest {
    }

    /**
     * Score an offer version; the job's external id is the offer id.
     *
     * @param version offer version
     */
    record AuditOffer(int version) implements JobRequest {
    }

    /**
     * Write optimization hints for an audited offer version; the job's external id is the offer id.
     *
     * @param version offer version
     */
    record OptimizeOffer(int version) implements JobRequest {
    }
}
