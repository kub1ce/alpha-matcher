package ru.urfu.alphamatcher.experiment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.*;
import static ru.urfu.alphamatcher.experiment.MatchingModel.*;

class I3EvidenceTest {
    private final PurposeParser parser=new PurposeParser();
    private List<DiagnosticFinding> parse(String text){return FinancialDiagnostics.parsing(parser.parse(text));}
    private DiagnosticFinding one(List<DiagnosticFinding> findings,String code){return findings.stream().filter(d->d.code().equals(code)).findFirst().orElseThrow();}
    @Test void bothIndividualControlDigitsAreActuallyRecordedAndBadFormatDoesNotStopOtherFields() {
        var valid=Inn.inspect("990000000115");assertTrue(valid.valid());assertEquals(List.of(1,5),valid.calculatedDigits());
        var bad=Inn.inspect("990000000125");assertFalse(bad.valid());assertEquals(2,bad.calculatedDigits().size());
        var d=parse("ИНН 990000000125; договор № DATE-7 от 29.02.2024");
        assertEquals(FAIL,one(d,"INN_CHECK_DIGIT_11").state());assertNotNull(one(d,"INN_CHECK_DIGIT_12"));
        assertEquals(PASS,one(d,"DOCUMENT_DATE").state());
        var malformed=parse("ИНН 12AB; договор № DATE-7 от 29.02.2023");
        assertEquals(FAIL,one(malformed,"INN_CHARACTERS").state());assertEquals(NOT_RUN,one(malformed,"INN_CHECKSUM").state());
        assertEquals(FAIL,one(malformed,"DOCUMENT_DATE").state());
        assertFalse(Inn.valid("0000000000"));assertFalse(Inn.valid("000000000000"));
    }
    @Test void taxIncludedAddedUnknownAndExemptDoNotShareAnInventedBase() {
        var included=one(parse("Сумма 1200.00, в том числе НДС 20% 200.00"),"VAT_ARITHMETIC");
        assertEquals(PASS,included.state());assertEquals("200.00",included.facts().get("expected"));assertEquals("0.00",included.facts().get("delta"));
        var added=one(parse("Налоговая база 1000.00, плюс НДС 20% 200.00"),"VAT_ARITHMETIC");
        assertEquals(PASS,added.state());assertEquals("B*r/100",added.facts().get("formula"));
        assertEquals(NOT_RUN,one(parse("Сумма 1200.00, НДС 200.00"),"VAT_ARITHMETIC").state());
        assertEquals(NOT_RUN,one(parse("Сумма 1200.00, в том числе НДС 200.00"),"VAT_ARITHMETIC").state());
        assertEquals(NOT_APPLICABLE,one(parse("Сумма 1000.00 без НДС"),"VAT_ARITHMETIC").state());
        var mismatch=one(parse("Сумма 1200.00, в т.ч. НДС 20% 199.99"),"VAT_ARITHMETIC");
        assertEquals(FAIL,mismatch.state());assertEquals("-0.01",mismatch.facts().get("delta"));
        assertEquals(DiagnosticFinding.Impact.ADVISORY,mismatch.impact());
    }
    @Test void malformedMoneyIsNotSilentlyAcceptedAsADecimalPrefix() {
        for(String text:List.of("Сумма 123.456 руб.","Сумма 1 23 руб.","Сумма 123,456 руб.")) {
            var d=parse(text);assertEquals(FAIL,one(d,"AMOUNT_DECIMAL").state(),text);
            assertEquals("null",one(d,"AMOUNT_DECIMAL").facts().get("value"));
        }
        assertEquals(NOT_RUN,one(parse("Сумма 1200.00 в т.ч. НДС 20% 200.001"),"VAT_ARITHMETIC").state());
    }
    @Test void periodsHaveCalendarBoundsAndBusinessPolicyIsNotInvented() {
        var quarter=one(parse("за IV квартал 2024"),"PERIOD_CALENDAR");assertEquals("2024-10-01",quarter.facts().get("from"));assertEquals("2024-12-31",quarter.facts().get("to"));
        var month=one(parse("за февраль 2024"),"PERIOD_CALENDAR");assertEquals("2024-02-29",month.facts().get("to"));
        var year=one(parse("за 2024 год"),"PERIOD_CALENDAR");assertEquals("2024-01-01",year.facts().get("from"));assertEquals("2024-12-31",year.facts().get("to"));
        assertEquals(FAIL,one(parse("за 31.12.2024-01.01.2024"),"PERIOD_CALENDAR").state());
        assertEquals(UNKNOWN,one(parse("договор № X-1 от 01.02.26"),"DOCUMENT_DATE").state());
        assertEquals(UNKNOWN,one(parse("договор № X-1 от 01.02"),"DOCUMENT_DATE").state());
        assertEquals(PASS,one(parse("за ноябрь 2059"),"PERIOD_CALENDAR").state());
        assertEquals(NOT_APPLICABLE,one(parse("за ноябрь 2059"),"PERIOD_BUSINESS_POLICY").state());
    }
    private Party payer(){return new Party(1L,"9900000017","9900000017",true,"ООО Агент","ООО Агент",null,null,null);}
    private Party recipient(){return new Party(2L,"9900000024","9900000024",true);}
    private Decision decision(String purpose,Map<String,Party> extra) {
        var parties=Map.of("PAYER",payer(),"RECIPIENT",recipient());var cp=new HashMap<>(parties);cp.putAll(extra);
        var f=parser.parse(purpose);var op=new Operation(1,purpose,"LOADED",true,null,parties,new BigDecimal("1200.0000"),LocalDateTime.of(2026,1,2,0,0));
        return MatchingEngine.evaluate(op,f,CandidateSearch.declaredFixture(f,List.of(new Candidate(7,"D-7",cp,LocalDate.of(2026,1,1)))));
    }
    @Test void safeAndReviewRetainExecutedAndUnexecutedEvidenceAndAdvisoryDoesNotBlock() {
        var d=decision("договор D-7 от 02.01.2026, ИНН 9900000017; Сумма платежа 1200.00 руб., в т.ч. НДС 20% 199.99",Map.of());
        assertEquals(Status.SAFE,d.status());assertEquals(FAIL,one(d.diagnostics(),"VAT_ARITHMETIC").state());
        assertEquals(PASS,one(d.diagnostics(),"BANK_AMOUNT_COMPARE").state());assertEquals(FAIL,one(d.diagnostics(),"CONTRACT_DATE_COMPARE").state());
        assertEquals(NOT_RUN,one(d.diagnostics(),"ABSENCE_EVIDENCE_COMPLETE").state());
        assertEquals(NOT_RUN,one(d.diagnostics(),"INN_DATABASE_CLIENT").state()); // Declared fixture is not SQL.
        var review=decision("договор D-7, ИНН 1234567890",Map.of());assertEquals(Status.REVIEW,review.status());
        assertEquals(NOT_RUN,one(review.diagnostics(),"PARTY_PAYER").state());
        var mismatch=decision("договор D-7, ИНН 9900000017; Сумма платежа 1300.00 руб.",Map.of());
        assertEquals("100.0000",one(mismatch.diagnostics(),"BANK_AMOUNT_COMPARE").facts().get("delta"));
        assertEquals(NOT_APPLICABLE,one(decision("договор D-7, ИНН 9900000017; Сумма 1300.00",Map.of()).diagnostics(),"BANK_AMOUNT_COMPARE").state());
    }
    @Test void subjectRoleNeedsActualContractRoleAndOwnedInnNotOnlyAName() {
        String text="договор D-7; агент ООО Агент, ИНН 9900000017";
        var unknown=decision(text,Map.of());assertEquals(Status.REVIEW,unknown.status());assertEquals(UNKNOWN,one(unknown.diagnostics(),"ROLE_CONFIRMATION").state());
        var confirmed=decision(text,Map.of("AGENT",payer()));assertEquals(Status.SAFE,confirmed.status());
        assertEquals(PASS,one(confirmed.diagnostics(),"ROLE_CONFIRMATION").state());assertEquals("true",one(confirmed.diagnostics(),"ROLE_CONFIRMATION").facts().get("financialRoleConfirmed"));
        assertEquals(Status.REVIEW,decision("договор D-7; агент ООО Агент; ИНН 9900000017",Map.of("AGENT",payer())).status());
        var different=new Party(3L,"9900000031","9900000031",true,"ООО Агент","ООО Агент",null,null,null);
        assertEquals(Status.REVIEW,decision(text,Map.of("AGENT",different)).status());
    }
    @Test void roleNegationArchiveUncertaintyAndQuotationCannotBecomeConfirmedFacts() {
        for(String label:List.of("Не агент","Предполагаемый агент","Архивный агент","Цитата: агент")) {
            var d=decision("Договор D-7; "+label+" ООО Агент, ИНН 9900000017",Map.of("AGENT",payer()));
            assertEquals(Status.REVIEW,d.status(),label);
            assertEquals(UNKNOWN,one(d.diagnostics(),"ROLE_CONFIRMATION").state(),label);
        }
    }
    @Test void anUnknownClientLookupOriginCannotConfirmAThirdPerson() {
        var f=parser.parse("Оплата за ООО Чужой, ИНН 9900000031; договор D-7");
        var op=new Operation(1,"", "LOADED",true,null,Map.of("PAYER",payer(),"RECIPIENT",recipient()));
        var declared=CandidateSearch.declaredFixture(f,List.of(new Candidate(7,"D-7",op.parties())));
        var stranger=new Party(3L,"9900000031","9900000031",true,"ООО Чужой","ООО Чужой",null,null,null);
        var lookup=new CandidateSearch.ClientLookup(List.of(stranger),PurposeParser.Completeness.COMPLETE,List.of("9900000031"),CandidateSearch.Origin.UNKNOWN,"No provenance");
        var search=new CandidateSearch.Result(declared.candidates(),declared.evidence(),lookup);
        var role=one(FinancialDiagnostics.roles(op,f,search),"ROLE_CONFIRMATION");
        assertEquals("false",role.facts().get("thirdPartyConfirmed"));assertEquals("UNKNOWN",role.facts().get("payerRelation"));
    }
    @Test void whitespaceCannotDetachTheRoleFromItsParticipantOrTransferClause() {
        String gap="\u00a0 ".repeat(600);
        var f=parser.parse("Перечисление"+gap+"выручки принципалу"+gap+"ООО Агент, ИНН 9900000017; договор D-7");
        var role=f.paymentDetails().roles().stream().filter(r->r.role().equals("PRINCIPAL")).findFirst().orElseThrow();
        assertEquals("ООО Агент",role.participant());assertEquals("RECIPIENT",role.bankRoleHint());
        assertEquals(Status.REVIEW,decision("Перечисление"+gap+"выручки принципалу"+gap+"ООО Агент, ИНН 9900000017; договор D-7",Map.of("PRINCIPAL",payer())).status());
        var negated=parser.parse("Оплата не за"+gap+"ООО Агент, ИНН 9900000017; договор D-7");
        assertEquals(MentionContexts.Context.NEGATED,negated.paymentDetails().roles().stream().filter(r->r.role().equals("PAID_FOR")).findFirst().orElseThrow().context());
    }
    @Test void negativeAndForeignAmountsDoNotLoseTheirSignOrUnits() {
        assertEquals(new BigDecimal("-123.45"),parser.parse("Сумма -123-45 руб.").paymentDetails().amounts().getFirst().value());
        assertEquals(new BigDecimal("123.45"),parser.parse("Сумма +123.45 руб.").paymentDetails().amounts().getFirst().value());
        for(String suffix:List.of("USD","EUR","")) {
            var d=decision("Договор D-7, ИНН 9900000017; Сумма платежа 1200.00 "+suffix,Map.of());
            assertEquals(NOT_APPLICABLE,one(d.diagnostics(),"BANK_AMOUNT_COMPARE").state(),suffix);
        }
        assertEquals(NOT_RUN,one(parse("Сумма 1200.00 USD в т.ч. НДС 20% 200.00 руб."),"VAT_ARITHMETIC").state());
        assertEquals(PASS,one(parse("Сумма 1200.00 USD в т.ч. НДС 20% 200.00 долларов"),"VAT_ARITHMETIC").state());
        assertEquals(PASS,one(parse("Сумма 200.00 в т.ч. НДС 100% 100.00"),"VAT_ARITHMETIC").state());
        assertEquals(NOT_RUN,one(parse("Сумма 1200.00 в т.ч. НДС 0."+"0".repeat(1000)+"1% 200.00"),"VAT_ARITHMETIC").state());
    }
    @Test void unknownCanonicalNamesAndUnavailableDatabaseDatesDoNotAppearPassed() {
        assertEquals(UNKNOWN,one(parse("ИП Пряникова Зульфия Ароновка"),"NAME_MORPHOLOGY").state());
        assertEquals(UNKNOWN,one(parse("ФИО Коваль Е Б"),"NAME_MORPHOLOGY").state());
        var f=parser.parse("Договор Q-404 от 01.01.2026, ИНН 9900000017");
        var op=new Operation(1,"", "LOADED",true,null,Map.of("PAYER",payer(),"RECIPIENT",recipient()));
        var d=MatchingEngine.evaluate(op,f,CandidateSearch.declaredFixture(f,List.of()));
        assertEquals(Status.NO_CONTRACT,d.status());assertEquals(NOT_RUN,one(d.diagnostics(),"CONTRACT_DATE_COMPARE").state());
        assertEquals(NOT_RUN,one(parse("Сумма 1200.00 в т.ч. НДС 20% 200.00"),"VAT_LEGAL_POLICY").state());
    }
    @Test void lesseeIsNotARecipientSuffixButTheRealRecipientLabelStillWorks() {
        var lessee=parser.parse("Договор D-7; лизингополучатель ООО Агент, ИНН 9900000017");
        assertTrue(lessee.roleClaims().stream().noneMatch(c->c.role().equals("RECIPIENT")),lessee.roleClaims().toString());
        assertTrue(lessee.paymentDetails().roles().stream().anyMatch(r->r.role().equals("LESSEE")));
        var recipient=parser.parse("Договор D-7; получатель ООО Агент, ИНН 9900000017");
        assertTrue(recipient.roleClaims().stream().anyMatch(c->c.role().equals("RECIPIENT")));
    }
    @Test void recordedFinancialReasonsAreRussianWhileSqlProvenanceRemainsAvailable() {
        var d=decision("Договор D-7, ИНН 9900000017",Map.of());
        for(String code:List.of("CONTRACT_ANALYSIS_COMPLETE","CANDIDATE_SEARCH_COMPLETE","CANDIDATE_ROWS_CONSISTENT","DATABASE_SEARCH")) {
            var reason=one(d.diagnostics(),code).reason();assertTrue(reason.matches("(?s).*[А-Яа-яЁё].*"),code+": "+reason);
        }
        assertTrue(one(d.diagnostics(),"DATABASE_SEARCH").facts().get("sourceDiagnostic").contains("finite fixture"));
    }
    @Test void anEmptyOrSkippedDatabasePlanIsNotReportedAsPassed() {
        var f=parser.parse("Оплата");
        var parties=Map.of("PAYER",payer(),"RECIPIENT",recipient());
        var op=new Operation(1,"Оплата","LOADED",true,null,parties);
        var empty=new CandidateSearch.Evidence(PurposeParser.Completeness.COMPLETE,List.of(),List.of(),List.of(),"FALLBACK",true,CandidateSearch.Origin.JDBC,"No executable search plan");
        var d=MatchingEngine.evaluate(op,f,new CandidateSearch.Result(List.of(),empty));
        assertEquals(Status.REVIEW,d.status());assertEquals(NOT_RUN,one(d.diagnostics(),"DATABASE_SEARCH").state());
        var linked=new Operation(1,"Оплата","LOADED",true,7L,parties);
        var skipped=MatchingEngine.evaluate(linked,f,CandidateSearch.unknown(f,List.of(),"Skipped operation; no search required"));
        assertEquals(Status.SKIPPED,skipped.status());assertEquals(NOT_RUN,one(skipped.diagnostics(),"DATABASE_SEARCH").state());
    }
    @Test void documentLookupUsesTheSameCaseAndDashNormalizationAsTheEngine() {
        var d=decision("договор d–7 от 01.01.2026, ИНН 9900000017",Map.of());
        assertEquals(Status.SAFE,d.status());assertEquals(PASS,one(d.diagnostics(),"DOCUMENT_LOOKUP").state());
        assertEquals(PASS,one(d.diagnostics(),"CONTRACT_DATE_COMPARE").state());
        assertTrue(one(d.diagnostics(),"DOCUMENT_LOOKUP").facts().get("referenceKeys").contains("D-7"));
    }
    @Test void originalTwentyInputsKeepDetailedEvidenceAndVatCalculations() throws Exception {
        List<String> corpus;
        try(var input=getClass().getResourceAsStream("/i1/customer-purposes.txt")){assertNotNull(input);corpus=new String(input.readAllBytes(),StandardCharsets.UTF_8).lines().toList();}
        assertEquals(20,corpus.size());
        var evidence=new ArrayList<String>();
        for(int i=0;i<corpus.size();i++) {
            var f=parser.parse(corpus.get(i));var diagnostics=FinancialDiagnostics.parsing(f);
            assertTrue(diagnostics.stream().allMatch(d->!d.reason().isBlank()));
            evidence.add("{\"case\":"+(i+1)+",\"original\":"+json(corpus.get(i))+",\"features\":"+json(f.toString())+",\"diagnostics\":["+String.join(",",diagnostics.stream().map(d->"{\"code\":"+json(d.code())+",\"state\":"+json(d.state().name())+",\"reason\":"+json(d.reason())+",\"facts\":"+json(d.facts().toString())+"}").toList())+"]}");
        }
        var four=one(parse(corpus.get(3)),"VAT_ARITHMETIC");assertEquals(FAIL,four.state());assertEquals("389508.20",four.facts().get("expected"));assertEquals("-55951.71",four.facts().get("delta"));
        var fourteen=one(parse(corpus.get(13)),"VAT_ARITHMETIC");assertEquals(FAIL,fourteen.state());assertEquals("102245.90",fourteen.facts().get("expected"));assertEquals("-78213.81",fourteen.facts().get("delta"));
        assertEquals(NOT_RUN,one(parse(corpus.get(15)),"VAT_ARITHMETIC").state());assertEquals(NOT_RUN,one(parse(corpus.get(10)),"VAT_ARITHMETIC").state());
        Path output=Path.of(System.getProperty("basedir")).resolve("target/corpus-evidence.json").normalize();
        Files.writeString(output,"[\n"+String.join(",\n",evidence)+"\n]\n",StandardCharsets.UTF_8);
    }
    private static String json(String s){return "\""+s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t")+"\"";}
}
