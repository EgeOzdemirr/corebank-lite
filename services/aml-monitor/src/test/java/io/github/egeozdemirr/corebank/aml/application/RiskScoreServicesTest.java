package io.github.egeozdemirr.corebank.aml.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerAlert;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModelConflictException;
import io.github.egeozdemirr.corebank.aml.domain.risk.ScoredAlert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.support.InMemoryProcessedEvents;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class RiskScoreServicesTest {

    private static final Instant START = Instant.parse("2026-12-21T12:00:00Z");
    private static final RiskScoreModel MODEL = new RiskScoreModel(1, Duration.ofDays(90));

    private final MutableClock clock = new MutableClock(START);
    private final InMemoryRiskData data = new InMemoryRiskData();
    private final RecordAccountCustomerService recordService = new RecordAccountCustomerService(data,
            new InMemoryProcessedEvents(), clock);
    private final RiskScoreModelService modelService = new RiskScoreModelService(data, clock);
    private final CalculateRiskScoresService calculateService = new CalculateRiskScoresService(data, data, MODEL);

    @Test
    void anOpeningRecordsItsAccountsCustomerOnce() {
        AccountId account = new AccountId(UUID.randomUUID());
        CustomerId customer = new CustomerId(UUID.randomUUID());
        EventId opening = new EventId(UUID.randomUUID());

        assertThat(recordService.record(opening, account, customer, START)).isTrue();
        assertThat(recordService.record(opening, account, customer, START)).isFalse();
        assertThat(recordService.record(new EventId(UUID.randomUUID()), account, customer, START)).isFalse();
        assertThat(data.customers).containsExactly(Map.entry(account, customer));
    }

    @Test
    void aModelIsRegisteredOnce_andKeepsItsHalfLife() {
        assertThat(modelService.register(MODEL)).isEqualTo(MODEL);
        assertThat(modelService.register(MODEL)).isEqualTo(MODEL);

        assertThatThrownBy(() -> modelService.register(new RiskScoreModel(1, Duration.ofDays(30))))
                .isInstanceOf(RiskScoreModelConflictException.class)
                .hasMessageContaining("new version");
        assertThat(modelService.register(new RiskScoreModel(2, Duration.ofDays(30))).version()).isEqualTo(2);
    }

    @Test
    void aCustomersScoreIsStoredWithItsBreakdown_andReplacedByTheNextOne() {
        CustomerId customer = new CustomerId(UUID.randomUUID());
        data.alerts.put(customer, List.of(alert(START), alert(START.minus(Duration.ofDays(90)))));

        assertThat(calculateService.customersWithAlerts()).containsExactly(customer);
        RiskScore first = calculateService.calculate(customer, START);
        RiskScore later = calculateService.calculate(customer, START.plus(Duration.ofDays(90)));

        assertThat(first.score()).isEqualTo(new BigDecimal("1.50"));
        assertThat(later.score()).isEqualTo(new BigDecimal("0.75"));
        assertThat(data.scores).containsExactly(Map.entry(customer, later));
    }

    @Test
    void alertsWithoutAKnownCustomer_areCounted() {
        data.withoutCustomer = 3;

        assertThat(calculateService.countAlertsWithoutCustomer()).isEqualTo(3);
    }

    private static CustomerAlert alert(Instant detectedAt) {
        return new CustomerAlert(new ScoredAlert(new AlertId(UUID.randomUUID()), new RuleReference(new RuleId("R01"),
                new RuleVersion(1)), new RuleWeight(BigDecimal.ONE), detectedAt), Optional.empty());
    }

    private static final class InMemoryRiskData implements AccountCustomers, ScoredAlerts, RiskScores,
            RiskScoreModels {

        private final Map<AccountId, CustomerId> customers = new ConcurrentHashMap<>();
        private final Map<CustomerId, List<CustomerAlert>> alerts = new ConcurrentHashMap<>();
        private final Map<CustomerId, RiskScore> scores = new ConcurrentHashMap<>();
        private final Map<Integer, RiskScoreModel> models = new ConcurrentHashMap<>();
        private long withoutCustomer;

        @Override
        public boolean record(AccountId account, CustomerId customer, Instant openedAt, Instant recordedAt) {
            return customers.putIfAbsent(account, customer) == null;
        }

        @Override
        public List<CustomerId> customersWithAlerts() {
            return new ArrayList<>(alerts.keySet());
        }

        @Override
        public List<CustomerAlert> alertsOf(CustomerId customer) {
            return alerts.getOrDefault(customer, List.of());
        }

        @Override
        public long countWithoutCustomer() {
            return withoutCustomer;
        }

        @Override
        public void replace(RiskScore score) {
            scores.put(score.customer(), score);
        }

        @Override
        public void addIfAbsent(RiskScoreModel model, Instant registeredAt) {
            models.putIfAbsent(model.version(), model);
        }

        @Override
        public Optional<RiskScoreModel> find(int version) {
            return Optional.ofNullable(models.get(version));
        }
    }
}
