package ru.urfu.alphamatcher.matching;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.sql.SQLException;
import ru.urfu.alphamatcher.parsing.EnginePaymentPurposeParser;
import ru.urfu.alphamatcher.experiment.MatchingModel.*;

class StoredDecisionEvidenceTest {
    private Decision decision() {
        var p=new EnginePaymentPurposeParser().parse("ИНН 7712345678; договор № D-001; Сумма 1200.00 в т.ч. НДС 20% 199.99; Кузнецову Полину Андреевну");
        return new Decision(42,Status.REVIEW,null,List.of(101L),p.features(),List.of(),null,p.structuredDiagnostics());
    }
    @Test void roundTripPreservesExactAuditAndTypedEvidence() throws Exception {
        var d=decision();var snapshot=DecisionSnapshot.capture(d,"исходный текст");
        String audit=JdbcBulkPreview.decisionEvidence(d),stored=StoredDecisionEvidence.pack(audit,snapshot);
        assertEquals(audit,JdbcBulkPreview.decodeEvidence(stored));
        assertEquals(snapshot,StoredDecisionEvidence.snapshot(stored,42,"REVIEW",null));
        assertEquals("1200.00",StoredDecisionEvidence.snapshot(stored,42,"REVIEW",null).payment().amounts().getFirst().value().toPlainString());
    }
    @Test void rejectsCorruptionAndRowSubstitution() throws Exception {
        var d=decision();String stored=StoredDecisionEvidence.pack(JdbcBulkPreview.decisionEvidence(d),DecisionSnapshot.capture(d,"saved"));
        assertThrows(SQLException.class,()->StoredDecisionEvidence.snapshot(stored,43,"REVIEW",null));
        assertThrows(SQLException.class,()->StoredDecisionEvidence.snapshot(stored,42,"SAFE",101L));
        assertThrows(SQLException.class,()->JdbcBulkPreview.decodeEvidence(stored.replace("saved","changed")));
        assertThrows(SQLException.class,()->JdbcBulkPreview.decodeEvidence("view1:broken"));
    }
    @Test void historicalPlainAndCompressedAuditsRemainOpaqueAndUnchanged() throws Exception {
        String old="ENGINE:1.2.13-i3-evidence\nDecision[opaque legacy]";
        var bytes=new java.io.ByteArrayOutputStream();
        try(var zip=new java.util.zip.GZIPOutputStream(bytes)){zip.write(old.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        assertEquals(old,JdbcBulkPreview.decodeEvidence("gzip1:"+java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())));
        assertEquals(old,JdbcBulkPreview.decodeEvidence(old));
        assertNull(StoredDecisionEvidence.snapshot(old,42,"REVIEW",null));
    }
}
