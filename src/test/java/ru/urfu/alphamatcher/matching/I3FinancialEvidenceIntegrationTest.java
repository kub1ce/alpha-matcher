package ru.urfu.alphamatcher.matching;

import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ru.urfu.alphamatcher.experiment.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.urfu.alphamatcher.experiment.MatchingModel.*;
import static ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.*;

/** Real SQL, synthetic identities, rollback after every case. No production role dictionary changes. */
@EnabledIfEnvironmentVariable(named="ALPHA_BR_DISPOSABLE",matches="true")
class I3FinancialEvidenceIntegrationTest {
    private Connection open()throws SQLException {
        var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:33368/matching_engine_exp?useSSL=false&allowPublicKeyRetrieval=true","matcher",System.getenv("MATCHING_DB_PASSWORD"));
        c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);return c;
    }
    private void sql(Connection c,String sql)throws SQLException {try(var q=c.createStatement()){q.executeUpdate(sql);}}
    private Decision match(Connection c,String purpose)throws Exception {
        try(var q=c.prepareStatement("UPDATE operation SET payment_purpose=? WHERE id=1")){q.setString(1,purpose);assertEquals(1,q.executeUpdate());}
        return new MatchingEngine(new JdbcMatchingRepository(),new PurposeParser()).match(c,1);
    }
    private void legalName(Connection c)throws Exception {
        sql(c,"UPDATE client SET name='ООО Агент' WHERE id=1");sql(c,"UPDATE operation_party SET name='ООО Агент' WHERE operation_id=1 AND client_id=1");
    }
    private void contractRole(Connection c,String code,long client)throws Exception {
        try(var q=c.prepareStatement("INSERT INTO contract_party_role(code,name) VALUES(?,?)")){q.setString(1,code);q.setString(2,"Синтетическая роль "+code);q.executeUpdate();}
        try(var q=c.prepareStatement("INSERT INTO contract_party(contract_id,role_id,client_id) SELECT 101,id,? FROM contract_party_role WHERE code=?")){q.setLong(1,client);q.setString(2,code);assertEquals(1,q.executeUpdate());}
    }
    private DiagnosticFinding finding(Decision d,String code){return d.diagnostics().stream().filter(f->f.code().equals(code)).findFirst().orElseThrow();}
    @ParameterizedTest @CsvSource(delimiter='|',value={"AGENT|агент","PRINCIPAL|принципал","COMMISSIONER|комиссионер","COMMITTENT|комитент","BORROWER|заёмщик","LENDER|кредитор","SURETY|поручитель","GUARANTOR|гарант","LESSEE|лизингополучатель","LESSOR|лизингодатель","TENANT|арендатор","LANDLORD|арендодатель","REPRESENTATIVE|представитель"})
    void subjectRolesAreConfirmedOnlyByAnActualMatchingContractRole(String code,String label)throws Exception {
        try(var c=open()){try{
            legalName(c);String text="Договор D-001; "+label+" ООО Агент, ИНН 9900000017";
            var unknown=match(c,text);assertEquals(Status.REVIEW,unknown.status());assertEquals(UNKNOWN,finding(unknown,"ROLE_CONFIRMATION").state());
            contractRole(c,code,1);var confirmed=match(c,text);assertEquals(Status.SAFE,confirmed.status(),confirmed.toString());
            var role=finding(confirmed,"ROLE_CONFIRMATION");assertEquals(PASS,role.state());assertEquals("true",role.facts().get("financialRoleConfirmed"));
            sql(c,"UPDATE contract_party SET client_id=3 WHERE contract_id=101 AND role_id=(SELECT id FROM contract_party_role WHERE code='"+code+"')");
            assertEquals(Status.REVIEW,match(c,text).status());
            assertEquals(Status.REVIEW,match(c,"Не "+label+" ООО Агент, ИНН 9900000017; Договор D-001").status());
        }finally{c.rollback();}}
    }
    @Test void calendarBankAmountAndClientLookupAreBasedOnActualDatabaseValues()throws Exception {
        try(var c=open()){try{
            sql(c,"UPDATE operation SET amount_rub=1200.0000 WHERE id=1");
            var d=match(c,"Договор D-001 от 01.01.2026, ИНН 9900000017; Сумма платежа 1200.00 руб., в т.ч. НДС 20% 199.99");
            assertEquals(Status.SAFE,d.status());assertEquals(PASS,finding(d,"INN_DATABASE_CLIENT").state());
            assertEquals("JDBC",finding(d,"INN_DATABASE_CLIENT").facts().get("origin"));
            assertEquals(PASS,finding(d,"CONTRACT_DATE_COMPARE").state());assertEquals(PASS,finding(d,"BANK_AMOUNT_COMPARE").state());assertEquals(FAIL,finding(d,"VAT_ARITHMETIC").state());
            var normalized=match(c,"Договор d–001 от 01.01.2026, ИНН 9900000017");
            assertEquals(Status.SAFE,normalized.status());assertEquals(PASS,finding(normalized,"DOCUMENT_LOOKUP").state());assertEquals(PASS,finding(normalized,"CONTRACT_DATE_COMPARE").state());
            var bad=match(c,"Договор D-001 от 02.01.2026, ИНН 9900000017; Сумма платежа 1300.00 руб.");
            assertEquals(FAIL,finding(bad,"CONTRACT_DATE_COMPARE").state());assertEquals("100.0000",finding(bad,"BANK_AMOUNT_COMPARE").facts().get("delta"));
            var absent=match(c,"Договор D-001; ИНН 9900000049"); // Valid checksum, absent from local client table.
            assertEquals(FAIL,finding(absent,"INN_DATABASE_CLIENT").state());assertEquals(Status.REVIEW,absent.status());
        }finally{c.rollback();}}
    }
    @Test void studentCanBeThePayerButANameAloneDoesNotConfirmAnotherBeneficiary()throws Exception {
        try(var c=open()){try{
            sql(c,"UPDATE operation_party SET client_id=4,inn='990000000115',name=NULL WHERE operation_id=1 AND role_id=(SELECT id FROM operation_party_role WHERE code='PAYER')");
            String same="Договор D-12; обучающийся Примеров Тестимир Примерович, ИНН 990000000115";
            var d=match(c,same);assertEquals(Status.SAFE,d.status(),d.toString());assertEquals("SAME_PAYER",finding(d,"ROLE_CONFIRMATION").facts().get("payerRelation"));
            assertEquals(PASS,finding(d,"ROLE_CONFIRMATION").state());assertEquals("false",finding(d,"ROLE_CONFIRMATION").facts().get("financialRoleConfirmed"));
            var noOwnership=match(c,"Договор D-12; ИНН 990000000115; обучающийся Примеров Тестимир Примерович");
            assertEquals(UNKNOWN,finding(noOwnership,"ROLE_CONFIRMATION").state());
            var conflict=match(c,"Договор D-12; обучающийся Другов Другимир Другович, ИНН 990000000115");
            assertEquals(FAIL,finding(conflict,"ROLE_CONFIRMATION").state());assertEquals(Status.REVIEW,conflict.status());
            assertEquals(Status.REVIEW,match(c,"Договор D-12; за Примеров Тестимир Примерович, ИНН 990000000115").status());
        }finally{c.rollback();}}
    }
    @Test void transferClausesBindTheRecipientOnlyWithTheCorrespondingDatabaseRole()throws Exception {
        try(var c=open()){try{
            String text="Перечисление выручки принципалу. Договор D-001; ИНН 9900000017";
            assertEquals(Status.REVIEW,match(c,text).status());
            contractRole(c,"PRINCIPAL",2);
            var d=match(c,text);assertEquals(Status.SAFE,d.status(),d.toString());
            assertEquals("RECIPIENT",finding(d,"ROLE_CONFIRMATION").facts().get("bankRoleHint"));
            assertEquals("true",finding(d,"ROLE_CONFIRMATION").facts().get("financialRoleConfirmed"));
            sql(c,"UPDATE client SET name='ООО Чужой' WHERE id=3");
            var namedMismatch=match(c,"Перечисление выручки принципалу ООО Чужой, ИНН 9900000031; Договор D-001");
            assertEquals(Status.REVIEW,namedMismatch.status());assertEquals(FAIL,finding(namedMismatch,"ROLE_CONFIRMATION").state());
            assertEquals("false",finding(namedMismatch,"ROLE_CONFIRMATION").facts().get("financialRoleConfirmed"));
            sql(c,"UPDATE contract_party SET client_id=1 WHERE contract_id=101 AND role_id=(SELECT id FROM contract_party_role WHERE code='PRINCIPAL')");
            var mismatch=match(c,text);assertEquals(Status.REVIEW,mismatch.status());assertEquals(FAIL,finding(mismatch,"ROLE_CONFIRMATION").state());
        }finally{c.rollback();}}
    }
    @Test void thirdPersonRequiresActualIdentityEvidenceAndServiceForDoesNotMeanPaidFor()throws Exception {
        try(var c=open()){try{
            sql(c,"UPDATE client SET name='ООО Чужой' WHERE id=3");
            var paid=match(c,"Оплата за ООО Чужой, ИНН 9900000031; Договор D-001");
            assertEquals(Status.REVIEW,paid.status());assertEquals("true",finding(paid,"ROLE_CONFIRMATION").facts().get("thirdPartyConfirmed"));
            assertEquals("DIFFERENT_FROM_PAYER",finding(paid,"ROLE_CONFIRMATION").facts().get("payerRelation"));
            var unknown=match(c,"Оплата за ООО Чужой, ИНН 9900000049; Договор D-001");
            assertEquals(Status.REVIEW,unknown.status());assertEquals("false",finding(unknown,"ROLE_CONFIRMATION").facts().get("thirdPartyConfirmed"));
            assertEquals("UNKNOWN",finding(unknown,"ROLE_CONFIRMATION").facts().get("payerRelation"));
            var service=match(c,"Услуги для ООО Чужой, ИНН 9900000031; Договор D-001");
            assertEquals("SERVICE_FOR",finding(service,"ROLE_CONFIRMATION").facts().get("textRole"));
            assertEquals("false",finding(service,"ROLE_CONFIRMATION").facts().get("thirdPartyConfirmed"));
            assertEquals("false",finding(service,"ROLE_CONFIRMATION").facts().get("financialRoleConfirmed"));
        }finally{c.rollback();}}
    }
    @Test void duplicateClientIdentitiesCannotBecomeAUniqueFinancialRole()throws Exception {
        try(var c=open()){try{
            legalName(c);contractRole(c,"AGENT",1);
            String text="Договор D-001; агент ООО Агент, ИНН 9900000017";
            assertEquals(Status.SAFE,match(c,text).status());
            sql(c,"INSERT INTO client(id,client_type_id,inn,name) SELECT 99,client_type_id,inn,name FROM client WHERE id=1");
            var d=match(c,text);assertEquals(Status.REVIEW,d.status());
            assertEquals(UNKNOWN,finding(d,"ROLE_CONFIRMATION").state());
            assertEquals("true",finding(d,"ROLE_CONFIRMATION").facts().get("ambiguousClient"));
            assertEquals("false",finding(d,"ROLE_CONFIRMATION").facts().get("financialRoleConfirmed"));
        }finally{c.rollback();}}
    }
    @Test void severalBeneficiaryClaimsAreNotCollapsedIntoOneConfirmedParticipant()throws Exception {
        try(var c=open()){try{
            legalName(c);sql(c,"UPDATE client SET name='ООО Чужой' WHERE id=3");
            sql(c,"INSERT INTO contract_party(contract_id,role_id,client_id) SELECT 101,id,1 FROM contract_party_role WHERE code='BENEFICIARY'");
            var d=match(c,"Договор D-001; бенефициар ООО Агент, ИНН 9900000017; бенефициар ООО Чужой, ИНН 9900000031");
            assertEquals(Status.REVIEW,d.status());
            var roles=d.diagnostics().stream().filter(f->f.code().equals("ROLE_CONFIRMATION")).toList();
            assertEquals(2,roles.size());assertTrue(roles.stream().anyMatch(f->f.state()!=PASS));
        }finally{c.rollback();}}
    }
    @Test void allNameVariantsHaveSeparateRealSqlCoverageAndStillNeedTheSameInnIdentity()throws Exception {
        try(var c=open()){try{
            sql(c,"UPDATE client SET last_name='Гоглева',first_name='Евдокия',middle_name='Зековна' WHERE id=4");
            var f=new PurposeParser().parse("ФИО Гоглевой Евдокией Зековной; ИНН 990000000115");
            var search=new JdbcMatchingRepository().discover(c,f);assertEquals(PurposeParser.Completeness.COMPLETE,search.evidence().completeness());
            assertTrue(search.evidence().searchedKeys().contains("NAME:гоглева евдокия зековна"));assertEquals(new HashSet<>(search.evidence().requiredKeys()),new HashSet<>(search.evidence().searchedKeys()));
            assertTrue(search.candidates().stream().anyMatch(p->p.id()==108));
            sql(c,"UPDATE operation_party SET client_id=4,inn='990000000115',name=NULL WHERE operation_id=1 AND role_id=(SELECT id FROM operation_party_role WHERE code='PAYER')");
            assertEquals(Status.SAFE,match(c,"Договор D-12; ФИО Гоглевой Евдокией Зековной, ИНН 990000000115").status());
            assertEquals(Status.REVIEW,match(c,"Договор D-12; ФИО Гоглевой Евдокией Зековной, ИНН 9900000017").status());
        }finally{c.rollback();}}
    }
}
