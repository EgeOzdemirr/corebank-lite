package io.github.egeozdemirr.corebank.aml.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.CheckNoteService;
import io.github.egeozdemirr.corebank.aml.application.DecideWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.application.ReadWhitelistService;
import io.github.egeozdemirr.corebank.aml.application.RecordPartyNameRefusalService;
import io.github.egeozdemirr.corebank.aml.application.RecordViewService;
import io.github.egeozdemirr.corebank.aml.application.RecordWhitelistProposalService;
import io.github.egeozdemirr.corebank.aml.application.RevealWhitelistNoteService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.staff.PartyNameCheck;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistRules;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryWhitelist;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestTokens;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The sanctions whitelist over HTTP with the production security rules (ADR-0031, K15): analysts propose, supervisors
 * who did not propose decide, auditors only open notes, nobody else gets in, and a note leaves only through a
 * recorded opening.
 */
@WebMvcTest({WhitelistController.class, WhitelistDecisionController.class})
@Import(WhitelistApiTest.Configuration.class)
@ExtendWith(OutputCaptureExtension.class)
class WhitelistApiTest {

    private static final String PATH = "/api/v1/aml/sanctions-whitelist";
    private static final String ANALYST = TestTokens.staff(TestWhitelist.ANALYST.value(), "AML_ANALYST");
    private static final String SUPERVISOR = TestTokens.staff(TestWhitelist.SUPERVISOR.value(), "AML_SUPERVISOR");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private InMemoryWhitelist whitelist;

    @BeforeEach
    void emptyWhitelist() {
        whitelist.clear();
    }

    @Test
    void anAnalystProposes_andASupervisorApprovesAndRevokes() {
        MvcTestResult proposed = post(PATH, proposal(alert(), TestWhitelist.NOTE, 30), ANALYST);
        String location = proposed.getResponse().getHeader(HttpHeaders.LOCATION);

        assertThat(proposed).hasStatus(HttpStatus.CREATED).bodyJson().extractingPath("$.status")
                .isEqualTo("PROPOSED");
        assertThat(proposed).bodyText().doesNotContain(TestWhitelist.NOTE);
        MvcTestResult approved = post(location + "/approval", "", SUPERVISOR);
        assertThat(approved).hasStatusOk().bodyJson().extractingPath("$.decidedBy")
                .isEqualTo(TestWhitelist.SUPERVISOR.value());
        assertThat(approved).bodyJson().extractingPath("$.endsAt").isEqualTo("2027-01-20T08:00:00Z");
        assertThat(post(location + "/revocation", "", SUPERVISOR)).hasStatusOk().bodyJson()
                .extractingPath("$.status").isEqualTo("REVOKED");
        assertThat(get(location, ANALYST)).hasStatusOk().bodyJson().extractingPath("$.revokedBy")
                .isEqualTo(TestWhitelist.SUPERVISOR.value());
    }

    @Test
    void theQueueOfProposals_isReadInPages() {
        propose();
        WhitelistEntry second = propose();

        MvcTestResult page = get(PATH + "?status=PROPOSED&page=1&size=1", SUPERVISOR);

        assertThat(page).hasStatusOk().bodyJson().extractingPath("$.entries[0].whitelistEntryId")
                .isEqualTo(second.id().toString());
        assertThat(page).bodyJson().extractingPath("$.totalEntries").isEqualTo(2);
        assertThat(get(PATH + "?status=PROPOSED&size=101", SUPERVISOR)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(get(PATH + "?status=EXPIRED", SUPERVISOR)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    /** Someone who holds both roles still cannot decide on what they proposed. */
    @Test
    void theProposerCannotDecide_evenAsASupervisor() {
        String bothRoles = TestTokens.staff(TestWhitelist.ANALYST.value(), "AML_ANALYST", "AML_SUPERVISOR");
        String entry = PATH + "/" + propose().id();

        MvcTestResult approval = post(entry + "/approval", "", bothRoles);

        assertThat(approval).hasStatus(HttpStatus.FORBIDDEN).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("WHITELIST_SELF_DECISION");
        assertThat(post(entry + "/rejection", "", SUPERVISOR)).hasStatusOk();
        assertThat(post(entry + "/approval", "", SUPERVISOR)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void openingANote_takesAReason_isRecorded_andKeepsTheNoteOutOfTheLog(CapturedOutput log) {
        String reveals = PATH + "/" + propose().id() + "/note-reveals";

        MvcTestResult opened = post(reveals, "{\"reasonCode\":\"AUDIT_SAMPLING\"}", SUPERVISOR);

        assertThat(opened).hasStatusOk().bodyJson().extractingPath("$.note").isEqualTo(TestWhitelist.NOTE);
        assertThat(opened).hasHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, max-age=0, must-revalidate");
        assertThat(whitelist.reveals()).hasSize(1);
        assertThat(post(reveals, "{}", SUPERVISOR)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(whitelist.reveals()).hasSize(1);
        assertThat(log).contains("for AUDIT_SAMPLING").doesNotContain(TestWhitelist.NOTE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "too short", "                         "})
    void aProposalWithoutAProperNote_isRefused(String note) {
        assertThat(post(PATH, proposal(alert(), note, 30), ANALYST)).hasStatus4xxClientError();
        assertThat(whitelist.changes()).isEmpty();
    }

    @Test
    void anIncompleteOrTooLongProposal_isRefused_withoutEchoingItsNote() {
        String alert = alert().toString();

        assertThat(post(PATH, "{\"alertId\":\"" + alert + "\",\"note\":\"" + TestWhitelist.NOTE + "\"}", ANALYST))
                .hasStatus(HttpStatus.BAD_REQUEST).bodyText().doesNotContain(TestWhitelist.NOTE);
        assertThat(post(PATH, proposal(alert(), TestWhitelist.NOTE, 366), ANALYST))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("WHITELIST_VALIDITY_TOO_LONG");
        assertThat(post(PATH, proposal(new AlertId(UUID.randomUUID()), TestWhitelist.NOTE, 30), ANALYST))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void eachRoleDoesItsOwnPart() {
        String entry = PATH + "/" + propose().id();

        assertThat(post(PATH, proposal(alert(), TestWhitelist.NOTE, 30), SUPERVISOR)).hasStatus(HttpStatus.FORBIDDEN);
        for (String decision : new String[] {"/approval", "/rejection", "/revocation"}) {
            assertThat(post(entry + decision, "", ANALYST)).hasStatus(HttpStatus.FORBIDDEN);
        }
        assertThat(whitelist.changes()).extracting(WhitelistEntry::status).containsOnly(WhitelistStatus.PROPOSED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRANSFER_APPROVE", "TRANSFER_CREATE", "ACCOUNT_ADMIN", "USER_ADMIN"})
    void otherRoles_areForbidden(String role) {
        String entry = PATH + "/" + propose().id();
        String token = TestTokens.staff("staff-1", role);

        assertThat(get(entry, token)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(PATH + "?status=PROPOSED", token)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(entry + "/note-reveals", "{\"reasonCode\":\"INVESTIGATION\"}", token))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(whitelist.reveals()).isEmpty();
    }

    /** Internal audit does not depend on the staff it audits (ADR-0031): it opens a note itself, for a reason. */
    @Test
    void anAuditorOpensANote_forAReason_onTheRecord(CapturedOutput log) {
        String entry = PATH + "/" + propose().id();
        String auditor = TestTokens.staff("auditor-1", "AUDIT_READ");

        MvcTestResult opened = post(entry + "/note-reveals", "{\"reasonCode\":\"AUDIT_SAMPLING\"}", auditor);

        assertThat(opened).hasStatusOk().bodyJson().extractingPath("$.note").isEqualTo(TestWhitelist.NOTE);
        assertThat(whitelist.reveals()).singleElement().satisfies(reveal -> {
            assertThat(reveal.opened().by().value()).isEqualTo("auditor-1");
            assertThat(reveal.reason()).isEqualTo(RevealReason.AUDIT_SAMPLING);
        });
        assertThat(log).contains("opened by auditor-1 for AUDIT_SAMPLING").doesNotContain(TestWhitelist.NOTE);
        assertThat(post(entry + "/note-reveals", "{}", auditor)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post(entry + "/note-reveals", "{\"reasonCode\":\"INVESTIGATION\"}", auditor))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("AUDIT_REASON_REQUIRED");
        assertThat(whitelist.reveals()).hasSize(1);
    }

    /** A machine answers for no reason, so it opens no note, even with the auditors' role (ADR-0033). */
    @Test
    void aServiceAccountOpensNoNote() {
        String entry = PATH + "/" + propose().id();

        assertThat(post(entry + "/note-reveals", "{\"reasonCode\":\"AUDIT_SAMPLING\"}",
                TestTokens.serviceAccount("a-service", "AUDIT_READ"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(whitelist.reveals()).isEmpty();
    }

    /** The auditor takes the entries from the audit trail and changes nothing. */
    @Test
    void anAuditorDoesNothingElseWithTheWhitelist() {
        AlertId alert = alert();
        String entry = PATH + "/" + propose().id();
        String auditor = TestTokens.staff("auditor-1", "AUDIT_READ");

        assertThat(get(entry, auditor)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(get(PATH + "?status=PROPOSED", auditor)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post(PATH, proposal(alert, TestWhitelist.NOTE, 30), auditor)).hasStatus(HttpStatus.FORBIDDEN);
        for (String decision : new String[] {"/approval", "/rejection", "/revocation"}) {
            assertThat(post(entry + decision, "", auditor)).hasStatus(HttpStatus.FORBIDDEN);
        }
    }

    private AlertId alert() {
        return whitelist.alertOn(TestWhitelist.subject());
    }

    private WhitelistEntry propose() {
        assertThat(post(PATH, proposal(alert(), TestWhitelist.NOTE, 30), ANALYST)).hasStatus(HttpStatus.CREATED);
        return whitelist.changes().getLast();
    }

    private static String proposal(AlertId alert, String note, int validityDays) {
        return "{\"alertId\":\"" + alert + "\",\"reasonCode\":\"DIFFERENT_BIRTH_DATE\",\"note\":\"" + note
                + "\",\"validityDays\":" + validityDays + "}";
    }

    /** Entries name a customer's account and the list it matched, so looking at them is on record (ADR-0038). */
    @Test
    void lookingAtEntries_takesAReason() {
        for (String path : List.of(PATH + "?status=PROPOSED", PATH + "/" + UUID.randomUUID())) {
            assertThat(mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(ANALYST)).exchange())
                    .hasStatus(HttpStatus.BAD_REQUEST).bodyJson().extractingPath("$.errorCode")
                    .isEqualTo("VIEW_REASON_REQUIRED");
        }
    }

    private MvcTestResult get(String path, String token) {
        return view(path, "CASEWORK", token);
    }

    private MvcTestResult view(String path, String reason, String token) {
        return mvc.get().uri(path).param(ViewerResolver.REASON, reason)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    private MvcTestResult post(String path, String body, String token) {
        return mvc.post().uri(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).exchange();
    }

    /** The production security and use cases over a whitelist kept in memory. */
    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TokenProperties.class)
    @Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class,
            ProposeWhitelistEntryService.class, DecideWhitelistEntryService.class, ReadWhitelistService.class,
            RevealWhitelistNoteService.class, RecordWhitelistProposalService.class, CheckNoteService.class,
            RecordViewService.class, ViewerResolver.class, WebConfig.class})
    static class Configuration {

        @Bean
        RecordPartyNameRefusalService partyNameRefusals() {
            return new RecordPartyNameRefusalService(refusal -> { }, refusal -> { });
        }

        @Bean
        RecordedViews recordedViews() {
            return new RecordedViews();
        }

        @Bean
        InMemoryWhitelist inMemoryWhitelist() {
            return new InMemoryWhitelist();
        }

        @Bean
        PartyNameCheck partyNameCheck() {
            return new PartyNameCheck(new ConfiguredNameMatching().normaliser());
        }

        @Bean
        ListedEntries listedEntries() {
            return new ListedEntries(ShippedLists.inForce());
        }

        @Bean
        WhitelistRules whitelistRules() {
            return new WhitelistRules(new WhitelistValidity(365), Duration.ofDays(2922));
        }

        @Bean
        Clock clock() {
            return new MutableClock(TestWhitelist.PROPOSED_AT);
        }
    }
}
