package ru.urfu.alphamatcher.matching;

import java.util.List;
import ru.urfu.alphamatcher.experiment.*;
import ru.urfu.alphamatcher.experiment.MatchingModel.*;

/** Display projection of evidence already computed in the evaluation snapshot. */
public record DecisionSnapshot(int schema, String engineVersion, long operationId, Status status,
        Long proposedContractId, List<Long> candidateIds, String original, String normalized,
        PaymentDetails payment, List<NameMorphology.Analysis> names,
        List<DiagnosticFinding> diagnostics, List<Check> checks, CandidateSearch.Evidence search) {
    public DecisionSnapshot {
        if (schema != 1) throw new IllegalArgumentException("Неизвестная версия представления.");
        candidateIds=List.copyOf(candidateIds); names=List.copyOf(names);
        diagnostics=List.copyOf(diagnostics); checks=List.copyOf(checks);
    }
    public static DecisionSnapshot capture(Decision d, String original) {
        return new DecisionSnapshot(1,EngineBuild.VERSION,d.operationId(),d.status(),d.proposedContractId(),
                d.candidateIds(),original,d.features().normalized(),d.features().paymentDetails(),
                d.features().names().stream().map(NameNormalizer.Mention::morphology).toList(),
                d.diagnostics(),d.checks(),d.searchEvidence());
    }
    public static DecisionSnapshot parsing(ru.urfu.alphamatcher.parsing.ParseResult p) {
        return new DecisionSnapshot(1,EngineBuild.VERSION,0,null,null,List.of(),p.originalText(),
                p.features().normalized(),p.features().paymentDetails(),
                p.features().names().stream().map(NameNormalizer.Mention::morphology).toList(),
                p.structuredDiagnostics(),List.of(),null);
    }
}
