package ru.urfu.alphamatcher.experiment;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class I2PaymentDetailsTest {
    private final PurposeParser parser=new PurposeParser();
    private List<String> corpus() throws Exception {
        try(var input=getClass().getResourceAsStream("/i1/customer-purposes.txt")) {
            assertNotNull(input);return new String(input.readAllBytes(),StandardCharsets.UTF_8).lines().toList();
        }
    }
    @Test void originalCorpusHasTypedDocumentsAndNoTaxNames() throws Exception {
        var text=corpus();assertEquals(20,text.size());
        String[] contracts={"23/А","К-1289/45","1234/26","123/1",null,null,"69567-ТТТ-24-НО-Л","12345/КРЫУ/2019",null,null,null,"896/85",null,null,"НШ-53","567","4839-65",null,"RR563DG5","4886А2"};
        for(int i=0;i<20;i++) {
            var f=parser.parse(text.get(i));
            assertTrue(f.names().stream().noneMatch(n->n.surface().toLowerCase().contains("ндс")),"case "+(i+1));
            if(contracts[i]==null) assertTrue(f.contractDisplayNumbers().isEmpty(),"case "+(i+1));
            else assertEquals(List.of(contracts[i]),f.contractDisplayNumbers(),"case "+(i+1));
            for(var d:f.paymentDetails().documents())assertEquals(d.surface(),text.get(i).substring(d.start(),d.end()));
        }
        var one=parser.parse(text.getFirst()).paymentDetails();
        assertEquals("2026-10-18",one.documents().get(0).date().value());
        assertEquals("2026-03-05",one.documents().get(1).date().value());
        assertEquals(PaymentDetails.State.INVALID,one.innValues().getFirst().checksum());
        assertEquals(List.of(8),one.innValues().getFirst().actualDigits());assertEquals(List.of(1),one.innValues().getFirst().calculatedDigits());
        assertTrue(one.roles().stream().anyMatch(r->r.role().equals("PAID_FOR")&&r.participant().contains("СтройЭлектроМонтажСервис")));
        assertEquals("987654/1",parser.parse(text.get(5)).paymentDetails().documents().getFirst().number());
        assertEquals(PaymentDetails.DocumentKind.AGREEMENT,parser.parse(text.get(5)).paymentDetails().documents().getFirst().kind());
        assertEquals(PaymentDetails.State.AMBIGUOUS,parser.parse(text.get(7)).paymentDetails().documents().getFirst().numberState());
        assertTrue(parser.parse(text.get(10)).paymentDetails().roles().stream().anyMatch(r->r.role().equals("BRANCH_OF")&&r.participant().contains("РитейлСеть")));
        assertEquals("Пряникова Зульфия Ароновка",parser.parse(text.get(12)).names().getFirst().surface());
        assertEquals("ENTREPRENEUR",parser.parse(text.get(12)).paymentDetails().participants().getFirst().kind());
        assertEquals("Коваль Е Б",parser.parse(text.get(13)).names().getFirst().surface());
        assertTrue(NameNormalizer.initials("Коваль Е Б"));
        assertEquals(List.of("ооо кошки против собак"),parser.parse(text.get(16)).organizations());
        assertEquals(List.of("ооо улица за"),parser.parse(text.get(19)).organizations());
        assertEquals("ООО Улица ЗА",parser.parse(text.get(19)).paymentDetails().participants().getFirst().surface());
        assertEquals("2059-11",parser.parse(text.get(16)).paymentDetails().periods().getFirst().from());
        assertEquals(PaymentDetails.State.AMBIGUOUS,parser.parse(text.get(15)).paymentDetails().documents().getFirst().date().state());
        assertEquals(PaymentDetails.State.AMBIGUOUS,parser.parse(text.get(17)).paymentDetails().documents().getFirst().date().state());
        assertEquals("НЕ-456",parser.parse(text.get(17)).paymentDetails().documents().get(1).number());
        assertEquals("VAT",one.taxes().getFirst().amount().kind());assertTrue(one.amounts().isEmpty());
        var eleven=parser.parse(text.get(10)).paymentDetails();
        assertNull(eleven.taxes().getFirst().rate());assertEquals(new BigDecimal("56.78"),eleven.taxes().getFirst().amount().value());
        assertEquals(new BigDecimal("23456.00"),eleven.amounts().getFirst().value());
        assertTrue(parser.parse(text.get(4)).paymentDetails().roles().stream().anyMatch(r->r.role().equals("TOURIST")&&r.participant()!=null));
        assertTrue(parser.parse(text.get(12)).paymentDetails().roles().stream().anyMatch(r->r.role().equals("AGENT")&&r.participant()!=null));
    }
    @Test void allCustomerMoneyAndPeriodsRemainSeparateFromDocumentDates() throws Exception {
        var text=corpus();
        String[] totals={null,"128256.00",null,"2160000.00",null,"100000000.00",null,"567890.12",null,null,"23456.00",null,null,"567000.00",null,"123000.00",null,null,null,null};
        String[] rates={"22",null,null,"22","5",null,"22",null,null,null,null,null,null,"22",null,"22",null,"5",null,"5"};
        String[] vat={"12200.00",null,null,"333556.49","22654.00",null,"59508.20",null,null,null,"56.78",null,null,"24032.09",null,"85295",null,"1571.43",null,"1387.30"};
        for(int i=0;i<20;i++) {
            var d=parser.parse(text.get(i)).paymentDetails();
            if(totals[i]==null)assertTrue(d.amounts().isEmpty(),"total "+i);else assertEquals(new BigDecimal(totals[i]),d.amounts().getFirst().value());
            var tax=d.taxes().stream().filter(t->!t.exempt()).findFirst();
            if(rates[i]!=null)assertEquals(new BigDecimal(rates[i]),tax.orElseThrow().rate());
            if(vat[i]!=null)assertEquals(new BigDecimal(vat[i]),tax.orElseThrow().amount().value());
        }
        assertEquals("2022-10-03",parser.parse(text.get(3)).paymentDetails().periods().getFirst().from());
        assertEquals("2022-10-24",parser.parse(text.get(3)).paymentDetails().periods().getFirst().to());
        assertEquals("2021-12-17",parser.parse(text.get(3)).paymentDetails().documents().getFirst().date().value());
    }
    @ParameterizedTest @ValueSource(strings={"договор комиссии","договор финансового лизинга","договор на обучение","комиссионному договору","договор об оказании услуг","кредитному договору","контракт поставки"})
    void nominalContractGrammarDoesNotConsumeFollowingDocuments(String header) {
        var f=parser.parse("Оплата по "+header+" № Q-963/51 от 13.04.2025; счет № INV-72 от 14.04.2025");
        assertEquals(List.of("Q-963/51"),f.contractDisplayNumbers());assertEquals(PurposeParser.Completeness.COMPLETE,f.contractAnalysis());
        assertEquals(2,f.paymentDetails().documents().size());
    }
    @ParameterizedTest @ValueSource(strings={"В т.ч. НДС 20%, 1 234,56", "в т. ч. ндс 5%, 789-01", "в том числе НДС (7%) 24.03"})
    void taxFormulaIsNeverAPersonalName(String text) {assertTrue(parser.parse(text).names().isEmpty());assertFalse(parser.parse(text).paymentDetails().taxes().isEmpty());}
    @Test void observationsAreSeparateFromFinancialKeysAndIdentity() {
        var f=parser.parse("Агентское соглашение № AG-62 от 21.04.2025. Турист — Павлова Елена Сергеевна. Без НДС");
        assertTrue(f.contractReferences().isEmpty());assertFalse(f.thirdParty());assertTrue(f.roleClaims().isEmpty());
        assertTrue(f.paymentDetails().taxes().getFirst().exempt());
        assertFalse(NameNormalizer.confirm("Павлова Е С","Павлова Елена Сергеевна").fullNameMatched());
        assertFalse(parser.parse("договор не действует № D-001").contractAnalysis()==PurposeParser.Completeness.COMPLETE);
        assertTrue(parser.parse("Отчет комиссионера № К-77 от 12.02.2026").contractReferences().isEmpty());
    }
    @Test void dateAmbiguityAndMalformedInnAreRetainedWithoutGuessing() {
        assertEquals("2026-08-10",PaymentDetails.date("десятого августа две тысячи двадцать шестого года").value());
        assertEquals(PaymentDetails.State.INVALID,PaymentDetails.date("31.02.2026").state());
        assertNull(PaymentDetails.date("3.9.26").value());
        var f=parser.parse("ИНН 77А1234567; по договору № N-971; Сумма 918-36, НДС не облагается");
        assertEquals("77А1234567",f.paymentDetails().innValues().getFirst().surface());
        assertEquals(PaymentDetails.State.INVALID,f.paymentDetails().innValues().getFirst().format());
        assertEquals(PaymentDetails.State.NOT_PERFORMED,f.paymentDetails().innValues().getFirst().checksum());
        assertEquals(List.of("N-971"),f.contractDisplayNumbers());
    }
    @Test void organizationBoundariesPreserveAbbreviationsAndInternalParentheses() {
        assertEquals(List.of("ооо центр (урал)"),parser.parse("За ООО Центр (Урал). НДС не облагается").organizations());
        assertEquals(List.of("ооо завод им. ленина"),parser.parse("За ООО Завод им. Ленина. Без НДС").organizations());
        assertEquals(List.of("ооо ндс и договор № 7"),parser.parse("ООО «НДС и договор № 7»").organizations());
    }
}
