package ru.urfu.alphamatcher.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import ru.urfu.alphamatcher.demo.DemoSession;
import ru.urfu.alphamatcher.matching.JdbcDemoDataService;

/** All owned saved runs, using the shared ten-row server pagination. */
final class JdbcMatchingHistory extends Div {
    private final JdbcDemoDataService data;
    private final Div rows=UiParts.div("report-table-body");
    private final AppPagination pagination;
    private int page;
    JdbcMatchingHistory(JdbcDemoDataService data) {
        this.data=data;pagination=new AppPagination(index -> {page=index;refresh();});
        add(rows,pagination);refresh();
        addAttachListener(e -> {
            var remove=DemoSession.onUserChanged(() -> {page=0;refresh();});
            addDetachListener(detach -> remove.run());
        });
    }
    private void refresh() {
        rows.removeAll();if(DemoSession.user()==null)return;
        var jobs=data.bulkPreview();var result=jobs.history(DemoSession.user(),page);page=result.page();
        for(var meta:result.rows()) {
            var saved=result.states().get(meta.id());
            String state=saved.executionStatus()!=null?"Автопривязка: "+JdbcMatchingPanel.status(saved.executionStatus())+" · привязано: "+saved.applied():saved.queued()!=null?"Ручной разбор: "+saved.queued():"Сохранённый предпросмотр";
            var row=UiParts.div("matching-controls",UiParts.text("",meta.started().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"))+" · "+meta.from()+" - "+meta.to()),UiParts.text("muted",state));
            row.add(UiParts.button("app-action app-action--secondary","Открыть результаты",() -> UI.getCurrent().navigate("section/matching?job="+meta.id())),
                    UiParts.button("app-action app-action--secondary","Повторить запуск",() -> UI.getCurrent().navigate("section/matching?repeat="+meta.id())));rows.add(row);
        }
        if(result.total()==0)rows.add(UiParts.text("report-empty","Сохранённых массовых заданий пока нет."));
        pagination.update(result.total(),page);
    }
}
