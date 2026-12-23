package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/**
 * The notes and the parties of a case as JSON, each in a file encrypted with its own key (ADR-0034). Nothing else in a
 * pack is confidential. The manifest has the digests of the encrypted files only; one of the text would let anybody
 * test a guess of it for ever.
 */
final class EncryptedFiles {

    static final String NOTES = "notes.json.enc";
    static final String PARTIES = "parties.json.enc";

    private final JsonMapper jsonMapper;

    EncryptedFiles(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    static String nameOf(EvidencePart part) {
        return switch (part) {
            case NOTES -> NOTES;
            case PARTIES -> PARTIES;
        };
    }

    List<PackFile> of(CaseEvidence evidence, PackKeys keys) {
        return Stream.of(EvidencePart.values())
                .map(part -> encrypted(nameOf(part), contentOf(part, evidence), keys.of(part))).toList();
    }

    private PackFile encrypted(String name, Object content, EvidenceKey key) {
        return new PackFile(name, OpenSslEncryption.encrypt(
                jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(content), key));
    }

    private static Object contentOf(EvidencePart part, CaseEvidence evidence) {
        UUID caseId = evidence.closedCase().id().value();
        return switch (part) {
            case NOTES -> new Notes(caseId, evidence.confidential().notes().stream()
                    .map(note -> written(note, evidence.steps())).toList());
            case PARTIES -> new Parties(caseId, evidence.confidential().parties().stream()
                    .map(EncryptedFiles::transfer).toList());
        };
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

    record Notes(UUID caseId, List<Note> notes) {

        Notes {
            notes = List.copyOf(notes);
        }
    }

    record Parties(UUID caseId, List<Transfer> transfers) {

        Parties {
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
