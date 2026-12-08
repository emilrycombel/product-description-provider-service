package pl.descgen.ui;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferSubmissionResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.offer.OfferView;
import pl.descgen.core.port.in.LlmAdministration;
import pl.descgen.core.port.in.OfferUseCases;

/** Offer audit pages: send an offer, follow its versions, read scores and optimization hints. */
@Controller
@RequestMapping("/admin/offers")
public class OfferUiController {

    private static final String MESSAGE = "message";
    private static final String MODEL_NAMES = "modelNames";
    static final int LIST_LIMIT = 100;

    private final OfferUseCases offers;
    private final LlmAdministration llm;

    public OfferUiController(OfferUseCases offers, LlmAdministration llm) {
        this.offers = offers;
        this.llm = llm;
    }

    /**
     * The send-an-offer form.
     *
     * @param offerId           Allegro offer id
     * @param title             current title
     * @param description       Allegro description JSON, or HTML
     * @param imageUrls         one image URL per line
     * @param category          category id or path
     * @param productId         product of this service with verified facts
     * @param parameters        offer parameters, JSON
     * @param keywordEvidence   search-demand evidence, JSON
     * @param auditModel        model for OFFER_AUDIT, or empty for the default
     * @param optimizationModel model for OFFER_OPTIMIZATION, or empty for the default
     * @param force             analyse again although nothing changed
     */
    public record OfferForm(@Nullable String offerId, @Nullable String title, @Nullable String description,
            @Nullable String imageUrls, @Nullable String category, @Nullable String productId,
            @Nullable String parameters, @Nullable String keywordEvidence, @Nullable String auditModel,
            @Nullable String optimizationModel, @Nullable Boolean force) {
    }

    @GetMapping
    public String list(Model page) {
        page.addAttribute("offers", offers.offers(LIST_LIMIT));
        page.addAttribute(MODEL_NAMES, llm.models().stream().map(LlmModel::name).toList());
        Map<LlmStage, String> defaults = llm.stageDefaults();
        String fallback = defaults.getOrDefault(LlmStage.DESCRIPTION, "none") + " (the DESCRIPTION default)";
        page.addAttribute("auditDefault", defaults.getOrDefault(LlmStage.OFFER_AUDIT, fallback));
        page.addAttribute("optimizationDefault", defaults.getOrDefault(LlmStage.OFFER_OPTIMIZATION, fallback));
        return "admin/offers";
    }

    @PostMapping
    public String submit(@ModelAttribute OfferForm form,
            @RequestParam(name = "files", required = false) @Nullable List<MultipartFile> files,
            RedirectAttributes flash) throws IOException {
        OfferSubmissionResult result = offers.submit(UiOffers.submission(form, files == null ? List.of() : files));
        flash.addFlashAttribute(MESSAGE, result.unchanged()
                ? "Nothing changed since version " + result.version() + "; tick Force to analyse it again"
                : "Version " + result.version() + " stored; the audit is queued");
        return redirect(result);
    }

    @PostMapping("/{offerId}/reanalyse")
    public String reanalyse(@PathVariable String offerId, @RequestParam(required = false) @Nullable String auditModel,
            @RequestParam(required = false) @Nullable String optimizationModel, RedirectAttributes flash) {
        OfferSubmissionResult result = offers.reanalyse(ExternalId.of(offerId),
                UiOffers.models(auditModel, optimizationModel));
        flash.addFlashAttribute(MESSAGE, "Version " + result.version() + " stored with the same content; the audit "
                + "is queued");
        return redirect(result);
    }

    private static String redirect(OfferSubmissionResult result) {
        return "redirect:/admin/offers/" + URLEncoder.encode(result.offerId().value(), StandardCharsets.UTF_8)
                + "?v=" + result.version();
    }

    @GetMapping("/{offerId}")
    public String offer(@PathVariable String offerId, @RequestParam(required = false) @Nullable Integer v,
            Model page) {
        ExternalId id = ExternalId.of(offerId);
        List<OfferView> versions = offers.versions(id);
        OfferView view = v == null ? versions.getFirst() : offers.version(id, v);
        OfferVersion version = view.version();
        page.addAttribute("versions", versions);
        page.addAttribute("view", view);
        page.addAttribute("latestVersion", versions.getFirst().version().version());
        page.addAttribute("currentSections", UiOffers.sections(version.content().description()));
        page.addAttribute(MODEL_NAMES, llm.models().stream().map(LlmModel::name).toList());
        OfferStepResult<OfferAudit> audit = version.audit();
        if (audit != null) {
            page.addAttribute("audit", OfferPage.audit(audit.answer().result()));
            page.addAttribute("auditJson", UiOffers.pretty(audit.answer().result()));
        }
        OfferStepResult<OfferOptimization> optimization = version.optimization();
        if (optimization != null) {
            page.addAttribute("optimization", OfferPage.optimization(optimization.answer().result()));
            page.addAttribute("optimizationJson", UiOffers.pretty(optimization.answer().result()));
            List<OfferOptimization.Section> proposed = optimization.answer().proposedDescription();
            if (proposed != null) {
                page.addAttribute("proposedSections", UiOffers.sections(proposed));
            }
        }
        return "admin/offer";
    }

    @ExceptionHandler(DomainException.class)
    public String domainError(DomainException e, Model model) {
        model.addAttribute("error", e.code() + ": " + e.getMessage());
        return "admin/error";
    }
}
