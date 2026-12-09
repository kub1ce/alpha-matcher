package ru.urfu.alphamatcher.ui;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.*;

/** Compatibility entry point; all JDBC jobs use the main matching page. */
@Route(value="section/bulk-preview",layout=MainLayout.class)
@PageTitle("Автопривязка - А.Выгодоприобретатель")
public class BulkPreviewView extends Div implements BeforeEnterObserver {
    @Override public void beforeEnter(BeforeEnterEvent event) {
        event.forwardTo("section/matching",event.getLocation().getQueryParameters());
    }
}
