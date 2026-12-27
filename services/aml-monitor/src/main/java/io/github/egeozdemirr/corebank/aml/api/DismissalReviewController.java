package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService;
import io.github.egeozdemirr.corebank.aml.application.ReviewDismissalService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The sample of dismissals supervisors review (ADR-0032, K10). Analysts cannot see it. */
@RestController
public class DismissalReviewController {

    static final String QUEUE = "/api/v1/aml/dismissal-reviews";

    private static final Logger LOG = LoggerFactory.getLogger(DismissalReviewController.class);

    private final ReadCaseworkService casework;
    private final ReviewDismissalService reviews;

    public DismissalReviewController(ReadCaseworkService casework, ReviewDismissalService reviews) {
        this.casework = casework;
        this.reviews = reviews;
    }

    @GetMapping(QUEUE)
    public PageResponse<DismissalToReviewResponse> awaitingReview(
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = AlertController.DEFAULT_PAGE_SIZE)
            @Min(1) @Max(AlertController.MAX_PAGE_SIZE) int size, Viewer viewer) {
        return PageResponse.from(casework.dismissalsAwaitingReview(new PageQuery(page, size), viewer),
                DismissalToReviewResponse::from);
    }

    @PostMapping(AlertController.PATH + "/{alertId}/dismissal-review")
    public DismissalResponse review(@PathVariable UUID alertId, @Valid @RequestBody ReviewDismissalRequest body,
                                    Principal supervisor) {
        Dismissal reviewed = reviews.review(new AlertId(alertId), body.verdict(), new StaffId(supervisor.getName()));
        LOG.info("Dismissal of alert {} {} by {}", alertId, body.verdict(), supervisor.getName());
        return DismissalResponse.from(reviewed);
    }
}
