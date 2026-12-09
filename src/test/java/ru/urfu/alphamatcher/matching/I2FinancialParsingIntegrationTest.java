package ru.urfu.alphamatcher.matching;

import java.sql.DriverManager;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.urfu.alphamatcher.experiment.*;
import static org.junit.jupiter.api.Assertions.*;

/** Existing consistent SQL parties, real discovery, transaction rollback after every counterexample. */
@EnabledIfEnvironmentVariable(named="ALPHA_BR_DISPOSABLE",matches="true")
class I2FinancialParsingIntegrationTest {
    @ParameterizedTest @ValueSource(strings={
            "по договору комиссии № D-001", "по договору финансового лизинга № D-001",
            "по договору на обучение № D-001", "по агентскому договору № D-001",
            "по договору № D-001. В т.ч. НДС 20%, 166-67",
            "по договору № D-001. В т. ч. НДС (5%) 47,62"})
    void correctedExtractionCanBeSafeOnlyWithAllExistingSqlConditions(String body) throws Exception {
        var d=decision("Оплата "+body+", ИНН 9900000017");
        assertEquals(MatchingModel.Status.SAFE,d.status(),d.toString());
        assertEquals(101L,d.proposedContractId());assertEquals(List.of(101L),d.candidateIds());
        assertTrue(d.checks().stream().allMatch(MatchingModel.Check::passed));
        assertEquals(PurposeParser.Completeness.COMPLETE,d.searchEvidence().completeness());
    }
    @ParameterizedTest @ValueSource(strings={
            "По договору комиссии № D-DUP-1, ИНН 9900000017",
            "Агентское соглашение № D-001, ИНН 9900000017",
            "Договор лизинга № D-001, ИНН 9900000018",
            "Договор № D-001, ИНН 9900000017; ФИО Коваль Е Б",
            "Договор № D-001, ИНН 9900000017; ИП Астахова Лилия Мироновка",
            "Договор № D-001 не действует, ИНН 9900000017",
            "Оплата за ООО Другой участник. Договор № D-001, ИНН 9900000017"})
    void richerObservationsCannotBypassFinancialGuards(String text) throws Exception {
        var d=decision(text);assertEquals(MatchingModel.Status.REVIEW,d.status(),d.toString());assertNull(d.proposedContractId());
    }
    private static MatchingModel.Decision decision(String text) throws Exception {
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:33368/matching_engine_exp?useSSL=false&allowPublicKeyRetrieval=true",
                "matcher",System.getenv("MATCHING_DB_PASSWORD"))) {
            c.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);
            try {
                try(var q=c.prepareStatement("UPDATE operation SET payment_purpose=? WHERE id=1")) {q.setString(1,text);assertEquals(1,q.executeUpdate());}
                return new MatchingEngine(new JdbcMatchingRepository(),new PurposeParser()).match(c,1);
            } finally {c.rollback();}
        }
    }
}
