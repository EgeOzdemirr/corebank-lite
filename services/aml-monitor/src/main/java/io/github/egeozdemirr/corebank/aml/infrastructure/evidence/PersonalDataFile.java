package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only file of a pack with personal data (ADR-0034): the case's notes and its transfers' parties as JSON,
 * encrypted. The manifest has the digest of the encrypted file only; one of the text would let anybody test a guess of
 * it for ever.
 */
final class PersonalDataFile {

    static final String NAME = "personal-data.json.enc";

    private final JsonMapper jsonMapper;

    PersonalDataFile(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    PackFile of(CaseEvidence evidence, EvidenceKey key) {
        Content content = new Content(evidence.closedCase().id().value(),
                evidence.personal().notes().stream().map(note -> written(note, evidence.steps())).toList(),
                evidence.personal().parties().stream().map(PersonalDataFile::transfer).toList());
        return new PackFile(NAME, OpenSslEncryption.encrypt(
                jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(content), key));
    }

    private static Note written(StepNote note, List<CaseStep> steps) {
        return new Note(note.step(), steps.get(note.step() - 1).action(), note.note().value());
    }

    private static Transfer transfer(AlertedParties examined) {
        Optional<PartyDetails> parties = examined.parties();
        return new Transfer(examined.transfer().value(), examined.state(),
                parties.map(known -> known.sourceIban().value()).orElse(null),
                parties.map(known -> known.targetIban().value()).orElse(null),
                parties.map(known -> known.beneficiaryName().value()).orElse(null));
    }

    record Content(UUID caseId, List<Note> notes, List<Transfer> transfers) {

        Content {
            notes = List.copyOf(notes);
            transfers = List.copyOf(transfers);
        }
    }

    record Note(int step, CaseAction action, String note) {
    }

    /** The parties are null unless the state is KEPT. */
    record Transfer(UUID transferId, AlertPartyState state, @Nullable String sourceIban, @Nullable String targetIban,
                    @Nullable String beneficiaryName) {
    }
}
