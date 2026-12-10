package ru.urfu.alphamatcher.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.vaadin.browserless.BrowserlessTest;
import com.vaadin.browserless.internal.Routes;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.server.VaadinService;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import ru.urfu.alphamatcher.demo.DemoContractService;
import ru.urfu.alphamatcher.demo.DemoDataService;
import ru.urfu.alphamatcher.demo.DemoRole;
import ru.urfu.alphamatcher.demo.DemoSession;

class ContractsViewComponentTest extends BrowserlessTest {
    @Override protected Routes discoverRoutes() { return new Routes(); }

    @Test void firstClickReversesTheDisplayedDefaultNumberOrder() {
        discoverRoutes(Set.of("ru.urfu.alphamatcher.ui")).register(VaadinService.getCurrent().getContext());
        DemoSession.login(DemoRole.OPERATIONS);
        var data = new DemoDataService();
        var view = new ContractsView(data, new DemoContractService(data));
        UI.getCurrent().add(view);
        var sort = all(view).filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getText().equals("Номер договора")).findFirst().orElseThrow();
        String initial = firstNumber(view);
        assertEquals("asc", sort.getElement().getAttribute("data-sort-state"));
        sort.click();
        assertEquals("desc", sort.getElement().getAttribute("data-sort-state"));
        assertNotEquals(initial, firstNumber(view));
        sort.click();
        assertEquals("asc", sort.getElement().getAttribute("data-sort-state"));
        assertEquals(initial, firstNumber(view));
    }

    private static String firstNumber(Component root) {
        return all(root).filter(component -> component.hasClassName("registry-reference"))
                .findFirst().orElseThrow().getElement().getText();
    }

    private static Stream<Component> all(Component root) {
        return Stream.concat(Stream.of(root), root.getChildren().flatMap(ContractsViewComponentTest::all));
    }
}
