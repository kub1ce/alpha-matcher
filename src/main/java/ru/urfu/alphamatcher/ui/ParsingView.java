package ru.urfu.alphamatcher.ui;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import ru.urfu.alphamatcher.parsing.EnginePaymentPurposeParser;
import ru.urfu.alphamatcher.parsing.ParseResult;
import ru.urfu.alphamatcher.parsing.PaymentPurposeParser;

@Route(value = "section/parsing", layout = MainLayout.class)
@PageTitle("Разбор назначения платежа - А.Выгодоприобретатель")
public class ParsingView extends Div {
    private static final Map<String, String> EXAMPLES = examples();
    private final PaymentPurposeParser parser;
    private final TextArea input = new TextArea("Текст назначения платежа");
    private final Select<String> example = new Select<>();
    private final Span error = UiParts.text("parsing-error", "");
    private final Div output = UiParts.div("parsing-output");

    public ParsingView(PaymentPurposeParser parser) {
        this.parser = parser;
        setClassName("parsing-page app-page");
        input.setWidthFull();
        input.setMaxLength(EnginePaymentPurposeParser.MAX_LENGTH);
        input.setPlaceholder("Введите назначение платежа или загрузите пример");
        input.setValueChangeMode(ValueChangeMode.EAGER);
        input.addValueChangeListener(event -> output.setVisible(false));
        example.setLabel("Пример назначения");
        example.setItems(EXAMPLES.keySet());
        example.setPlaceholder("Выберите пример");
        example.addValueChangeListener(event -> {
            if (event.getValue() != null) {
                input.setValue(EXAMPLES.get(event.getValue()));
                error.setText("");
            }
        });
        var check = UiParts.button("app-action app-action--primary", "Проверить", this::check);
        var clear = UiParts.button("app-action app-action--secondary", "Очистить", () -> {
            input.clear();
            example.clear();
            error.setText("");
            output.setVisible(false);
        });
        add(UiParts.div("registry-filters parsing-input",
                UiParts.text("registry-title", "Разбор назначения платежа"),
                input,
                UiParts.div("parsing-actions", example, check, clear), error));
        output.setVisible(false);
        add(output);
    }

    private void check() {
        try {
            ParseResult result = parser.parse(input.getValue());
            error.setText("");
            output.removeAll();
            output.add(AnalysisDetails.render(ru.urfu.alphamatcher.matching.DecisionSnapshot.parsing(result)));
            output.setVisible(true);
        } catch (IllegalArgumentException exception) {
            error.setText(exception.getMessage());
            output.setVisible(false);
        }
    }

    private static Map<String, String> examples() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("ФИО, ИНН и договор", "Оплата за Иванова Ивана Ивановича, ИНН 123456789012, по договору AG-2026-031");
        values.put("Оплата организации", "Оплата ООО «Ромашка» по договору № AG-2026-014 за поставку оборудования");
        values.put("Платёж за третье лицо", "Платёж за третье лицо по дог. № AG-2026-031");
        values.put("Несколько ИНН", "ИНН 7707083893; ИНН 000012345627. Оплата услуг.");
        values.put("Несколько договоров", "Оплата по договору AG-2026-014 и по договору AG-2026-021");
        values.put("Без реквизитов", "Оплата консультационных услуг за октябрь");
        values.put("Некорректный ИНН", "ИНН 1234567890, оплата по договору № AG-2026-044");
        values.put("Пробелы и сокращения", "Оплата\u00a0по дог.\u00a0№ 45/26\nФИО: Петров Пётр Петрович");
        return Collections.unmodifiableMap(values);
    }
}
