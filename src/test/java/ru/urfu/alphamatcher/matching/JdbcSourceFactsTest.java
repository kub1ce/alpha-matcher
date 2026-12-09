package ru.urfu.alphamatcher.matching;

import java.sql.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Real JDBC source facts, independent of a status-only oracle. */
@EnabledIfEnvironmentVariable(named="I52_SOURCE_QA",matches="true")
class JdbcSourceFactsTest {
    static final String URL="jdbc:mysql://127.0.0.1:33368/alpha_matcher_ui_demo?useSSL=false&allowPublicKeyRetrieval=true";
    static Connection open()throws SQLException{return DriverManager.getConnection(URL,"ui_demo",System.getenv("ALPHA_DEMO_PASSWORD"));}
    static void update(String sql)throws SQLException{try(var c=open();var q=c.createStatement()){q.executeUpdate(sql);}}
    static JdbcDemoDataService service()throws Exception{return new JdbcDemoDataService(URL,"ui_demo",System.getenv("ALPHA_DEMO_PASSWORD"),System.getenv("ALPHA_DEMO_OWNER"),true);}
    @Test void repeatedAnalysisRetainsKnownBankAmountAndDate()throws Exception {
        update("UPDATE operation SET amount_rub=1200.00,operation_at='2026-10-01 10:00:00',status_id=(SELECT id FROM operation_status WHERE code='PROCESSED'),payment_purpose='Договор D-001, ИНН 9900000017; Сумма платежа 1300.00 руб.' WHERE id=1");
        var data=service();var shown=data.state().operation("EXP-001");var repeated=data.reanalyze(shown);
        var bank=repeated.diagnostics().stream().filter(f->f.code().equals("BANK_AMOUNT")).findFirst().orElseThrow();
        assertEquals("PASS",bank.state().name(),"A known bank amount must remain known in repeat analysis");
        assertNotEquals("null",bank.facts().get("amountRub"));
        assertEquals(0,new BigDecimal("1200.00").compareTo(new BigDecimal(bank.facts().get("amountRub"))));
        assertEquals("2026-10-01T10:00",bank.facts().get("operationAt"));
        var compare=repeated.diagnostics().stream().filter(f->f.code().equals("BANK_AMOUNT_COMPARE")).findFirst().orElseThrow();
        assertEquals("FAIL",compare.state().name());assertEquals(0,new BigDecimal("100.00").compareTo(new BigDecimal(compare.facts().get("delta"))));
        assertEquals("PROCESSED",data.operationStatus("EXP-001"));
        try(var c=open();var q=c.createStatement();var r=q.executeQuery("SELECT contract_id FROM operation WHERE id=1")){assertTrue(r.next());assertNull(r.getObject(1));}
    }
    @Test void missingAmountIsNotDisplayedAsZero()throws Exception {
        update("UPDATE operation SET amount_rub=NULL WHERE id=2");var data=service();var unknown=data.state().operation("EXP-002");
        assertNull(unknown.amount());assertEquals("Не указана",unknown.amountText());
        update("UPDATE operation SET amount_rub=0 WHERE id=2");var zero=data.state().operation("EXP-002");assertEquals(0,zero.amount().signum());assertNotEquals(unknown.amountText(),zero.amountText());
        update("UPDATE operation SET amount_rub=1234.56 WHERE id=2");var positive=data.state().operation("EXP-002");assertEquals(0,new BigDecimal("1234.56").compareTo(positive.amount()));
    }
}
