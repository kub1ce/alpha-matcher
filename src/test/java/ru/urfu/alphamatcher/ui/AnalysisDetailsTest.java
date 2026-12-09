package ru.urfu.alphamatcher.ui;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.vaadin.flow.component.Component;
import ru.urfu.alphamatcher.parsing.EnginePaymentPurposeParser;
import ru.urfu.alphamatcher.matching.DecisionSnapshot;

class AnalysisDetailsTest {
    private String text(Component c) {
        return c.getElement().getText()+"\n"+c.getChildren().map(this::text).reduce("",(a,b)->a+"\n"+b);
    }
    private String render(String input) {
        return text(AnalysisDetails.render(DecisionSnapshot.parsing(new EnginePaymentPurposeParser().parse(input))));
    }
    @Test void invalidInnDoesNotHideOtherEvidenceAndShowsDigits() {
        String t=render("ИНН 7712345678; договор № D-001 от 01.01.2026; Сумма 1200.00 в т.ч. НДС 20% 199.99");
        for(String expected:new String[]{"Длина: 10","фактическая 8, расчётная 1","D-001","01.01.2026","База расчёта: 1200.00","Расчётное значение: 200.00","Разница: -0.01","Предупреждение","финансовое решение не принималось"})assertTrue(t.contains(expected),expected);
    }
    @Test void bothDigitsAndMalformedInnHaveExplicitStates() {
        String t=render("ИНН 990000000115; ИНН 12345");
        assertTrue(t.contains("Контрольная цифра 11"));assertTrue(t.contains("Контрольная цифра 12"));
        assertTrue(t.contains("Допустимы 10 или 12 цифр"));assertTrue(t.contains("Не выполнялась"));
    }
    @Test void namesAndIndependentDocumentsKeepTheirOwnMeaning() {
        String t=render("За Кузнецову Полину Андреевну по договору № D-001 от 01.01.2026 и счёту № S-002 от 02.02.2026; НДС 20%");
        assertTrue(t.contains("Кузнецова Полина Андреевна"));assertTrue(t.contains("Кузнецову Полину Андреевну"));
        assertTrue(t.contains("S-002"));assertTrue(t.contains("02.02.2026"));assertTrue(t.contains("Не выполнялась"));
        assertEquals("Неприменима",AnalysisDetails.label("NOT_APPLICABLE"));
        assertEquals("Не определено",AnalysisDetails.label("UNKNOWN"));
        assertEquals("Обязательная проверка",AnalysisDetails.label("REQUIRED"));
    }
}
