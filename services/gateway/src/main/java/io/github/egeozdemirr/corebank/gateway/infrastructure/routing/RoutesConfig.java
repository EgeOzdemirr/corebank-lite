package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.UserRateLimitFilter;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

/**
 * The public API behind one entry point (ADR-0015). Paths are passed on unchanged, and so is the access token: each
 * service validates it again. Transfer writes (create, approve, reject: every POST under /api/v1/transfers) have a
 * stricter limit than everything else; their route is matched first. The reversal queue (/api/v1/reversals, a list
 * for staff) is served by the transfer service under the standard limit, the nightly reconciliation's runs
 * (/ops/reconciliation-runs, ADR-0023) by the account service. The consent API of open banking
 * (/api/v1/open-banking, ADR-0026), for third parties and customers, has the standard limit, and so has the AML API
 * of transaction monitoring (/api/v1/aml, ADR-0028), for AML staff, and the ITGC API (/api/v1/itgc, ADR-0033), for the
 * control reviewer and auditors. No other /ops path is routed.
 */
@Configuration
@EnableConfigurationProperties(RouteProperties.class)
public class RoutesConfig {

    private static final String ACCOUNT_ROOT = "/api/v1/accounts";
    private static final String ACCOUNTS = ACCOUNT_ROOT + "/**";
    private static final String TRANSFER_ROOT = "/api/v1/transfers";
    private static final String TRANSFERS = TRANSFER_ROOT + "/**";
    private static final String REVERSAL_QUEUE = "/api/v1/reversals";
    private static final String AUDIT = "/audit/**";
    private static final String RECONCILIATION_RUN_ROOT = "/ops/reconciliation-runs";
    private static final String RECONCILIATION_RUNS = RECONCILIATION_RUN_ROOT + "/**";
    private static final String OPEN_BANKING = "/api/v1/open-banking/**";
    private static final String AML = "/api/v1/aml/**";
    private static final String ITGC = "/api/v1/itgc/**";

    /** Every path the gateway routes; the security configuration denies all others. */
    public static final List<String> ROUTED_PATHS = List.of(ACCOUNT_ROOT, ACCOUNTS, TRANSFER_ROOT, TRANSFERS,
            REVERSAL_QUEUE, AUDIT, RECONCILIATION_RUN_ROOT, RECONCILIATION_RUNS, OPEN_BANKING, AML,
            ITGC);

    private static final int TRANSFER_WRITES_FIRST = -1;

    @Bean
    RouteLocator routes(RouteLocatorBuilder builder, RouteProperties destinations,
                        @Qualifier("standardRateLimit") UserRateLimitFilter standard,
                        @Qualifier("transferWriteRateLimit") UserRateLimitFilter transferWrites) {
        return builder.routes()
                .route("transfer-writes", route -> route.order(TRANSFER_WRITES_FIRST)
                        .method(HttpMethod.POST).and().path(TRANSFER_ROOT, TRANSFERS)
                        .filters(filters -> filters.filter(transferWrites))
                        .uri(destinations.transferService()))
                .route("transfers", route -> route.path(TRANSFER_ROOT, TRANSFERS)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.transferService()))
                .route("reversal-queue", route -> route.path(REVERSAL_QUEUE)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.transferService()))
                .route("accounts", route -> route.path(ACCOUNT_ROOT, ACCOUNTS)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.accountService()))
                .route("audit", route -> route.path(AUDIT)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.auditService()))
                .route("reconciliation-runs", route -> route.path(RECONCILIATION_RUN_ROOT, RECONCILIATION_RUNS)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.accountService()))
                .route("open-banking", route -> route.path(OPEN_BANKING)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.openBankingService()))
                .route("aml", route -> route.path(AML)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.amlMonitor()))
                .route("itgc", route -> route.path(ITGC)
                        .filters(filters -> filters.filter(standard))
                        .uri(destinations.itgcControls()))
                .build();
    }
}
