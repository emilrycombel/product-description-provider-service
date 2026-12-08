package pl.descgen.rest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.application.ResultPaths;
import pl.descgen.core.job.JobError;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferImage;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferSubmissionResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.offer.OfferView;

/** JSON bodies of the offer endpoints. */
final class OfferResponses {

    private OfferResponses() {
    }

    static String versionPath(OfferVersion v) {
        return ResultPaths.offer(v.offerId(), v.version());
    }

    static Map<String, @Nullable Object> submission(OfferSubmissionResult result) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("offerId", result.offerId().value());
        out.put("version", result.version());
        out.put("status", result.status());
        out.put("unchanged", result.unchanged());
        out.put("jobId", result.jobId());
        Map<String, @Nullable Object> links = Responses.links("version",
                Dtos.Link.to(ResultPaths.offer(result.offerId(), result.version())));
        UUID job = result.jobId();
        if (job != null) {
            links.put("job", Dtos.Link.to(Responses.API + "/jobs/" + job));
        }
        out.put("_links", links);
        return out;
    }

    static Map<String, @Nullable Object> summary(OfferView view) {
        OfferVersion v = view.version();
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("offerId", v.offerId().value());
        out.put("version", v.version());
        out.put("title", v.content().title());
        out.put("status", view.status());
        out.put("forced", v.forced());
        out.put("createdAt", v.createdAt());
        OfferStepResult<OfferAudit> audit = v.audit();
        out.put("qualityScore", audit == null ? null : audit.answer().qualityScore());
        out.put("classification", audit == null ? null : audit.answer().classification());
        out.put("recommendedAction", audit == null ? null : audit.answer().recommendedAction());
        OfferStepResult<OfferOptimization> optimization = v.optimization();
        out.put("optimizationAction", optimization == null ? null : optimization.answer().action());
        out.put("_links", Responses.links("self", Dtos.Link.to(versionPath(v))));
        return out;
    }

    static Map<String, @Nullable Object> list(List<OfferView> views) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("offers", views.stream().map(OfferResponses::summary).toList());
        return out;
    }

    static Map<String, @Nullable Object> versions(String offerId, List<OfferView> views) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("offerId", offerId);
        out.put("versions", views.stream().map(OfferResponses::summary).toList());
        return out;
    }

    static Map<String, @Nullable Object> view(OfferView view) {
        OfferVersion v = view.version();
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("offerId", v.offerId().value());
        out.put("version", v.version());
        out.put("status", view.status());
        JobError error = view.error();
        out.put("error", error == null ? null : Map.of("code", error.code(), "message", error.message(),
                "details", error.details()));
        out.put("forced", v.forced());
        out.put("createdAt", v.createdAt());
        out.put("contentHash", v.contentHash());
        out.put("models", v.models().requested());
        out.put("content", content(v));
        out.put("audit", audit(v.audit()));
        out.put("optimization", optimization(v.optimization()));
        Map<String, @Nullable Object> links = Responses.links("self", Dtos.Link.to(versionPath(v)),
                "versions", Dtos.Link.to(Responses.API + "/offers/" + v.offerId().value() + "/versions"));
        UUID auditJob = v.auditJobId();
        if (auditJob != null) {
            links.put("auditJob", Dtos.Link.to(Responses.API + "/jobs/" + auditJob));
        }
        UUID optimizationJob = v.optimizationJobId();
        if (optimizationJob != null) {
            links.put("optimizationJob", Dtos.Link.to(Responses.API + "/jobs/" + optimizationJob));
        }
        out.put("_links", links);
        return out;
    }

    private static Map<String, @Nullable Object> content(OfferVersion v) {
        OfferContent c = v.content();
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("title", c.title());
        out.put("description", OfferJson.tree(c.description()));
        List<Map<String, @Nullable Object>> images = new ArrayList<>();
        for (OfferImage image : c.images()) {
            Map<String, @Nullable Object> entry = new LinkedHashMap<>();
            entry.put("position", image.position());
            if (image.isInline()) {
                entry.put("inline", true);
                entry.put("sha256", image.sha256());
                entry.put("mediaType", image.mediaType());
                entry.put("href", versionPath(v) + "/images/" + image.position());
            } else {
                entry.put("url", image.reference());
            }
            images.add(entry);
        }
        out.put("images", images);
        out.put("category", c.category());
        out.put("parameters", OfferJson.tree(c.parameters()));
        out.put("keywordEvidence", OfferJson.tree(c.keywordEvidence()));
        out.put("performance", OfferJson.tree(c.performance()));
        out.put("gpsr", OfferJson.tree(c.gpsr()));
        out.put("productId", c.productId() == null ? null : String.valueOf(c.productId()));
        out.put("productDataVersion", c.productDataVersion());
        return out;
    }

    /** The audit as JSON, or JSON null before it exists. */
    private static @Nullable Object audit(@Nullable OfferStepResult<OfferAudit> step) {
        if (step == null) {
            return null;
        }
        OfferAudit a = step.answer();
        Map<String, @Nullable Object> out = step(step);
        out.put("qualityScore", a.qualityScore());
        out.put("titleScore", a.titleScore());
        out.put("descriptionScore", a.descriptionScore());
        out.put("galleryScore", a.galleryScore());
        out.put("classification", a.classification());
        out.put("recommendedAction", a.recommendedAction());
        out.put("scoreScope", a.scoreScope());
        out.put("result", OfferJson.tree(a.result()));
        return out;
    }

    /** The optimization as JSON, or JSON null before it exists. */
    private static @Nullable Object optimization(@Nullable OfferStepResult<OfferOptimization> step) {
        if (step == null) {
            return null;
        }
        OfferOptimization o = step.answer();
        Map<String, @Nullable Object> out = step(step);
        out.put("action", o.action());
        out.put("proposedTitle", o.proposedTitle());
        out.put("result", OfferJson.tree(o.result()));
        return out;
    }

    private static Map<String, @Nullable Object> step(OfferStepResult<?> step) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("model", step.model());
        out.put("modelVersion", step.modelVersion());
        out.put("prompt", step.prompt());
        out.put("at", step.at());
        out.put("checks", step.checks());
        return out;
    }
}
