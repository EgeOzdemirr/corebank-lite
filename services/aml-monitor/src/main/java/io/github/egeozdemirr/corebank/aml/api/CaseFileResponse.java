package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.ReadCaseworkService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A case with its whole record, first step first. Notes are not in it. */
public record CaseFileResponse(CaseResponse summary, List<CaseStepResponse> steps) {

    public CaseFileResponse {
        steps = List.copyOf(steps);
    }

    static CaseFileResponse from(ReadCaseworkService.CaseFile file) {
        return new CaseFileResponse(CaseResponse.from(file.amlCase()),
                file.steps().stream().map(CaseStepResponse::from).toList());
    }

    /** What was done, by whom and when, with the alerts that joined and the code of a decision. */
    public record CaseStepResponse(int number, CaseAction action, String actor, Instant at, List<UUID> alertIds,
                                   @Nullable String reasonCode) {

        public CaseStepResponse {
            alertIds = List.copyOf(alertIds);
        }

        static CaseStepResponse from(CaseStep step) {
            return new CaseStepResponse(step.number(), step.action(), step.actor().value(), step.at(),
                    step.alerts().stream().map(AlertId::value).toList(),
                    step.reason().map(CaseReason::name).orElse(null));
        }
    }
}
