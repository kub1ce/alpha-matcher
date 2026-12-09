package ru.urfu.alphamatcher.ui;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.router.BeforeEnterEvent;
import ru.urfu.alphamatcher.demo.*;
import ru.urfu.alphamatcher.matching.*;

/** Main matching UI backed by persisted JDBC jobs. Rendering never computes decisions. */
final class JdbcMatchingPanel extends Div {
    record RegistryFilter(DemoOperationState.Query query,DemoUser user) { }
    private final JdbcDemoDataService data;
    private final JdbcBulkPreview jobs;
    private final DemoMatchingDraft draft;
    private final DatePicker from=new DatePicker("Начало периода");
    private final DatePicker to=new DatePicker("Окончание периода");
    private final Checkbox processed=new Checkbox("Показать уже обработанные");
    private final Checkbox manual=new Checkbox("Показывать операции на ручном разборе");
    private final Select<String> recent=new Select<>();
    private final java.util.Map<String,JdbcBulkPreview.Metadata> recentMetadata=new java.util.HashMap<>();
    private final Div pageRows=UiParts.div("matching-rows");
    private final Div results=UiParts.div("matching-results");
    private final Div filterLabel=UiParts.div("muted");
    private final Div progress=UiParts.div("muted");
    private final AppPagination pagination;
    private final AtomicBoolean executing=new AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicReference<String> failure=new java.util.concurrent.atomic.AtomicReference<>();
    private JdbcBulkPreview.Page current;
    private DemoOperationState.Query filter;
    private String id;
    private boolean rendering;
    private boolean preparing;
    private boolean watchingRun;
    private com.vaadin.flow.component.html.Span executionLabel;
    private long page;
    private long generation;
    private JdbcBulkPreview.Counts totals;
    private JdbcBulkPreview.Metadata metadata;
    private final com.vaadin.flow.component.html.Span initiator=UiParts.text("matching-initiator", "");

    JdbcMatchingPanel(JdbcDemoDataService data) {
        this.data=data;this.jobs=data.bulkPreview();draft=DemoSession.matchingDraft();
        generation=DemoSession.employeeGeneration();id=draft.jdbcJob();page=draft.page();
        pagination=new AppPagination(index -> run(() -> {page=index;refresh();}));
        setClassName("matching-page app-page");
        if(DemoSession.user()==null)return;
        if(!jobs.available()){add(UiParts.text("analysis-warning","Массовая обработка недоступна: хранилище заданий не подготовлено. Обратитесь к администратору."));return;}
        initiator.setText("Инициатор: "+DemoSession.user().fullName());
        from.setI18n(new DatePicker.DatePickerI18n().setDateFormat("dd.MM.yyyy"));to.setI18n(new DatePicker.DatePickerI18n().setDateFormat("dd.MM.yyyy"));
        from.setValue(draft.from());to.setValue(draft.to());processed.setValue(draft.includeProcessed());manual.setValue(draft.includeManual());
        from.setRequiredIndicatorVisible(true);to.setRequiredIndicatorVisible(true);
        from.addValueChangeListener(e -> parametersChanged());to.addValueChangeListener(e -> parametersChanged());
        processed.addValueChangeListener(e -> parametersChanged());manual.addValueChangeListener(e -> parametersChanged());
        recent.setLabel("Сохранённые запуски");recent.setEmptySelectionAllowed(true);reloadRecent();
        recent.setItemLabelGenerator(job -> {
            if(job==null)return "Выберите сохранённый запуск";
            var meta=recentMetadata.get(job);
            if(meta==null)return job;
            return meta.started().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"))+" · "+meta.from()+" - "+meta.to();
        });
        recent.addValueChangeListener(e -> {if(!rendering&&e.getValue()!=null)run(() -> open(e.getValue()));});
        var intro=UiParts.div("matching-intro",UiParts.text("registry-title","Автоматическое сопоставление"),UiParts.text("registry-count","Поиск подходящих договоров и подтверждение привязок"));
        var controls=UiParts.div("matching-controls",initiator,
                action("Найти привязки",() -> start(false)),action("Повторить запуск",() -> start(true)));
        add(UiParts.div("registry-filters matching-setup",intro,UiParts.div("matching-parameters app-filter-controls",from,to,processed,manual),filterLabel,controls,progress),
                UiParts.div("matching-controls",recent,action("Обновить результаты",this::refresh)),results);
        addAttachListener(event -> {
            var ui=event.getUI();var poll=ui.addPollListener(e -> {
                String error=failure.getAndSet(null);
                if(watchingRun&&!preparing&&error==null)run(this::refreshExecution);
                else if(preparing||executing.get()||error!=null)run(this::refresh);
                if(error!=null)AppNotifications.warning("Выполнение остановлено",error);
            });
            var remove=DemoSession.onUserChanged(() -> {
                executing.set(false);preparing=false;watchingRun=false;generation=DemoSession.employeeGeneration();
                draft.jdbcJob(null);id=null;current=null;totals=null;metadata=null;page=0;filter=null;
                initiator.setText(DemoSession.user()==null?"":"Инициатор: "+DemoSession.user().fullName());
                results.removeAll();filterLabel.removeAll();progress.setText("Сотрудник изменён. Откройте или подготовьте своё задание.");
                ui.setPollInterval(-1);reloadRecent();
            });
            addDetachListener(detach -> {executing.set(false);poll.remove();remove.run();ui.setPollInterval(-1);});
        });
        if(!jobs.integrated())progress.setText("Для основного массового режима требуется миграция V9.");
        else if(id!=null)run(() -> open(id));
        else results.add(UiParts.text("matching-waiting","Нажмите «Найти привязки», чтобы увидеть предложения."));
    }
    void enter(BeforeEnterEvent event) {
        run(() -> {
            var incoming=ComponentUtil.getData(event.getUI(),RegistryFilter.class);
            ComponentUtil.setData(event.getUI(),RegistryFilter.class,null);
            var args=event.getLocation().getQueryParameters().getParameters();
            if(incoming!=null&&Objects.equals(incoming.user(),DemoSession.user())) {
                filter=incoming.query();rendering=true;
                if(filter.from()!=null)from.setValue(filter.from());if(filter.to()!=null)to.setValue(filter.to());
                processed.setValue(!"Не обработана".equals(filter.status()));rendering=false;
                filterLabel.setText("Фильтр реестра: "+filter.text()+" · "+filter.status()+" · "+filter.method());parametersChanged();
            }
            if(args.containsKey("job")) {openRequested(args.get("job").getFirst());return;}
            if(args.containsKey("repeat")) {
                String repeat=args.get("repeat").getFirst();
                if(repeat.matches("[0-9a-f-]{36}")){openRequested(repeat);start(true);return;}
                var run=data.state().batchRuns().stream().filter(r -> r.id().equals(repeat)).findFirst().orElse(null);
                if(run!=null){rendering=true;from.setValue(run.from());to.setValue(run.to());processed.setValue(run.includeProcessed());manual.setValue(run.includeManual());rendering=false;parametersChanged();start(false);}
                return;
            }
            if(args.containsKey("from")||args.containsKey("to")){filter=null;filterLabel.setText("");}
            for(var key:List.of("from","to"))if(args.containsKey(key)&&!args.get(key).getFirst().isBlank()) {
                (key.equals("from")?from:to).setValue(LocalDate.parse(args.get(key).getFirst()));
            }
        });
    }
    private void parametersChanged() {
        if(rendering)return;
        draft.parameters(from.getValue(),to.getValue(),processed.getValue(),manual.getValue());
        if(current!=null)run(this::refresh);
    }
    private void start(boolean repeat) {
        if(repeat&&id!=null)restoreParameters(jobs.metadata(DemoSession.user(),id));
        var query=filter==null?null:new DemoOperationState.Query(filter.text(),from.getValue(),to.getValue(),filter.status(),filter.method(),filter.sort(),filter.descending());
        String created=jobs.startMatching(DemoSession.user(),from.getValue(),to.getValue(),processed.getValue(),manual.getValue(),query);
        totals=null;page=0;open(created);reloadRecent();
        AppNotifications.success("Подготовка начата","Результаты сохраняются на сервере. Связи договоров не изменяются.");
    }
    private void restoreParameters(JdbcBulkPreview.Metadata meta) {
        metadata=meta;
        rendering=true;from.setValue(meta.from());to.setValue(meta.to());processed.setValue(meta.includeProcessed());manual.setValue(meta.parameters().includeManual());
        filter=meta.parameters().filter();rendering=false;draft.parameters(meta.from(),meta.to(),meta.includeProcessed(),meta.parameters().includeManual());
        filterLabel.setText(filter==null?"":"Сохранённый фильтр: "+filter.text()+" · "+filter.status()+" · "+filter.method());
    }
    private void open(String job) {
        executing.set(false);if(!Objects.equals(id,job)){page=0;totals=null;}
        restoreParameters(jobs.metadata(DemoSession.user(),job));id=job;draft.jdbcJob(id);refresh();
    }
    private void openRequested(String job) {
        try {open(job);}
        catch(IllegalArgumentException|IllegalStateException error) {
            id=null;current=null;metadata=null;totals=null;page=0;draft.jdbcJob(null);results.removeAll();
            UI.getCurrent().setPollInterval(-1);throw error;
        }
    }
    private void reloadRecent() {
        rendering=true;recent.clear();recentMetadata.clear();
        if(DemoSession.user()!=null){for(var meta:jobs.recentMetadata(DemoSession.user()))recentMetadata.put(meta.id(),meta);recent.setItems(recentMetadata.values().stream().sorted(java.util.Comparator.comparing(JdbcBulkPreview.Metadata::started).reversed().thenComparing(JdbcBulkPreview.Metadata::id)).map(JdbcBulkPreview.Metadata::id).toList());}
        rendering=false;
    }
    private void refresh() {
        DemoSession.requireSameEmployeeGeneration(generation);
        if(id==null)return;
        current=jobs.page(DemoSession.user(),id,page);results.getElement().setAttribute("data-job-id",id);page=current.index();draft.page(Math.toIntExact(page));
        var job=current.job();preparing="PREPARING".equals(job.status());
        var execution=jobs.execution().progress(DemoSession.user(),id);var queued=jobs.manualResult(DemoSession.user(),id);
        boolean sameParameters=metadata!=null&&Objects.equals(metadata.from(),from.getValue())&&Objects.equals(metadata.to(),to.getValue())&&metadata.includeProcessed()==processed.getValue()&&metadata.parameters().includeManual()==manual.getValue()&&Objects.equals(metadata.parameters().filter(),filter);
        boolean editable="READY".equals(job.status())&&execution==null&&queued==null&&sameParameters;
        watchingRun=execution!=null&&"RUNNING".equals(execution.status());
        getUI().ifPresent(ui -> ui.setPollInterval(preparing||watchingRun||executing.get()?1000:-1));
        results.removeAll();
        progress.setText(preparing?"Подготовлено операций: "+job.inspected():"Предпросмотр: "+status(job.status())+(job.reason()==null?"":" · "+job.reason()));
        if(!sameParameters)results.add(UiParts.text("analysis-warning","Параметры изменены. Нажмите «Найти привязки». Сохранённое задание не пересчитывалось."));
        if(preparing) {
            results.add(UiParts.div("matching-controls",action("Отменить поиск",() -> {jobs.cancel(DemoSession.user(),id);refresh();}),
                    action("Закрыть прерванную подготовку",() -> {if(!jobs.abandonInterrupted(DemoSession.user(),id))throw new IllegalStateException("Подготовка ещё активна.");refresh();})));
        }
        if("READY".equals(job.status())&&totals==null)totals=job.manual()==0?new JdbcBulkPreview.Counts(job.safe(),job.review(),job.absent(),job.skipped(),0):jobs.counts(DemoSession.user(),id,false);
        var counts=totals==null?new JdbcBulkPreview.Counts(job.safe(),job.review(),job.absent(),job.skipped(),job.manual()):totals;
        results.add(UiParts.div("matching-stats",stat("Рассмотрено",job.inspected()),stat("Можно привязать",counts.safe()),stat("Требуют проверки",counts.review()),stat("Нет договора",counts.absent()),stat("Уже на ручном разборе",counts.manual()),stat("Уже обработаны",counts.skipped())));
        if(execution!=null) {
            executionLabel=UiParts.text("matching-execution-status",executionText(execution));results.add(executionLabel);
            if(execution.reason()!=null)results.add(UiParts.text("analysis-warning",execution.reason()));
            if("RUNNING".equals(execution.status()))results.add(UiParts.div("matching-controls",action("Продолжить выполнение",this::execute),action("Остановить выполнение",() -> {executing.set(false);jobs.execution().cancel(DemoSession.user(),id);refresh();})));
            var journal=new Div();for(var row:jobs.execution().journal(DemoSession.user(),id,page*10))journal.add(UiParts.text("",row.reference()+" · "+status(row.outcome())+" · "+row.actor()+" · "+row.time()));
            results.add(new Details("Журнал исполнения этой страницы",journal));
        }
        if(queued!=null)results.add(UiParts.text("matching-execution-status","Передано на ручной разбор: "+queued.queued()+" · выбрано: "+queued.selected()+". История и аудит сохранены."));
        var selectPage=new Checkbox();selectPage.setAriaLabel("Выбрать все операции текущей страницы");selectPage.setEnabled(editable);
        selectPage.setValue(!current.rows().isEmpty()&&current.rows().stream().allMatch(JdbcBulkPreview.Result::selected));
        selectPage.setIndeterminate(current.rows().stream().anyMatch(JdbcBulkPreview.Result::selected)&&!selectPage.getValue());
        selectPage.addValueChangeListener(e -> {if(e.isFromClient())run(() -> {jobs.selectPage(DemoSession.user(),id,page,e.getValue());refresh();});});
        var header=UiParts.div("matching-grid matching-header",selectPage,UiParts.text("","Операция"),UiParts.text("","Дата и время"),UiParts.text("","Участники"),UiParts.text("","Сумма"),UiParts.text("","Договор"),UiParts.text("","Основания"),UiParts.text("","Состояние"));
        pageRows.removeAll();
        var presentations=data.bulkPresentations(DemoSession.user(),id,page);
        for(var row:current.rows())renderRow(row,editable,presentations.get(row.id()));
        pagination.update(Math.toIntExact(job.inspected()),Math.toIntExact(page));
        results.add(UiParts.div("matching-table-card",UiParts.div("matching-table-viewport",header,pageRows),pagination));
        if(editable) {
            var all=action("Выбрать все "+job.inspected()+" операций",() -> {jobs.selectAll(DemoSession.user(),id,true);refresh();});
            var apply=action("Привязать выбранные",() -> confirm(false));var queue=action("На ручной разбор",() -> confirm(true));
            apply.setEnabled(job.selected()>0&&counts.safe()>0);queue.setEnabled(job.selected()>0&&counts.manualEligible()>0);
            results.add(UiParts.div("matching-actionbar",UiParts.text("matching-selection-label","Выбрано: "+job.selected()),UiParts.div("matching-action-buttons",all,
                    action("Сбросить выбор",() -> {jobs.selectAll(DemoSession.user(),id,false);refresh();}),apply,queue)));
        }
    }
    private static String executionText(JdbcBulkExecution.Progress p) {return "Исполнение: "+status(p.status())+" · обработано: "+p.processed()+" · привязано: "+p.applied()+" · пакетов: "+p.packages();}
    private void refreshExecution() {
        DemoSession.requireSameEmployeeGeneration(generation);if(id==null)return;
        var p=jobs.execution().progress(DemoSession.user(),id);
        if(p==null||!"RUNNING".equals(p.status())){refresh();return;}
        if(executionLabel!=null)executionLabel.setText(executionText(p));
    }
    private Div stat(String label,long n) {return UiParts.div("matching-stat"+(label.equals("Можно привязать")?" safe":label.equals("Требуют проверки")||label.equals("Уже на ручном разборе")?" review":""),UiParts.text("matching-stat-title",label),UiParts.text("matching-stat-value",Long.toString(n)));}
    private void renderRow(JdbcBulkPreview.Result row,boolean editable,JdbcDemoDataService.BulkPresentation presentation) {
        var op=presentation==null?null:presentation.operation();
        var box=new Checkbox();box.setAriaLabel("Выбрать операцию "+row.reference());box.setValue(row.selected());box.setEnabled(editable);
        box.addValueChangeListener(e -> {if(e.isFromClient())run(() -> {jobs.select(DemoSession.user(),id,row.id(),e.getValue());refresh();});});
        String reason=switch(row.status()){case "SAFE" -> "Финансовые проверки пройдены";case "NO_CONTRACT" -> "Полный поиск не выявил допустимого договора";case "SKIPPED" -> "Операция недоступна для автопривязки";default -> "Есть ограничения или неоднозначность; раскройте основания";};
        pageRows.add(UiParts.div("matching-grid matching-row",box,OperationNavigation.link(row.reference(),row.reference(),"matching"),UiParts.text("registry-date",op==null?"Недоступно":op.date()),
                UiParts.div("matching-parties",UiParts.text("matching-party",op==null?"Операция удалена":op.payer().name()),UiParts.text("matching-party muted",op==null?"":"→ "+op.recipient().name())),
                UiParts.text("registry-amount",op==null?"-":!presentation.amountKnown()?"Не указана":op.amountText()),UiParts.text("matching-contract",row.contract()==null?"Нет предложения":"DB-"+row.contract()),
                UiParts.text("matching-reason",reason),UiParts.text("matching-status "+row.status().toLowerCase(),row.onManual()?"Уже на ручном разборе":AnalysisDetails.label(row.status()))));
        var detail=new Div();var disclosure=new Details("Основания решения · "+row.reference(),detail);disclosure.addClassName("matching-saved-detail");
        String opened=id;var user=DemoSession.user();disclosure.addOpenedChangeListener(e -> {
            if(e.isOpened()&&detail.getComponentCount()==0)run(() -> {
                DemoSession.requireSameEmployeeGeneration(generation);if(!Objects.equals(opened,id)||!Objects.equals(user,DemoSession.user()))throw new IllegalStateException("Открыто другое задание.");
                var saved=jobs.detail(user,opened,row.id());detail.add(UiParts.text("muted","Сохранённое решение на момент предпросмотра. Реквизиты строки показывают текущее состояние; применение проверит актуальность."));
                if(saved.snapshot()!=null)detail.add(AnalysisDetails.render(saved.snapshot()));else detail.add(UiParts.text("analysis-warning","Старый формат: структурированное объяснение не сохранено. Повторный анализ не выполнялся."));
                detail.add(new Details("Технический аудит решения",UiParts.text("analysis-technical",saved.audit())));
            });
        });pageRows.add(disclosure);
    }
    private void confirm(boolean queue) {
        if(metadata==null||!Objects.equals(metadata.from(),from.getValue())||!Objects.equals(metadata.to(),to.getValue())||metadata.includeProcessed()!=processed.getValue()||metadata.parameters().includeManual()!=manual.getValue()||!Objects.equals(metadata.parameters().filter(),filter))throw new IllegalStateException("Параметры изменены. Подготовьте новый предпросмотр.");
        var job=current.job();String confirmed=id;long employee=DemoSession.employeeGeneration();
        var counts=jobs.counts(DemoSession.user(),id,true);long eligible=queue?counts.manualEligible():counts.safe();
        if(eligible==0)throw new IllegalStateException("В выбранных операциях нет допустимых предложений для этого действия.");
        var dialog=new Dialog();dialog.setHeaderTitle(queue?"Передать на ручной разбор":"Подтвердить пакетную привязку");
        dialog.add(UiParts.div("matching-confirm",UiParts.text("","Всего выбрано: "+job.selected()),UiParts.text("","Доступно для действия: "+eligible),UiParts.text("","Уже находится в ручной очереди: "+counts.manual()),UiParts.text("muted","Перед применением все обязательные проверки выполняются повторно. Отмена ничего не меняет.")));
        var handled=new AtomicBoolean();dialog.getFooter().add(action("Отмена",dialog::close),action("Подтвердить",() -> {
            if(!dialog.isOpened()||!handled.compareAndSet(false,true))return;
            DemoSession.requireSameEmployeeGeneration(employee);if(!Objects.equals(id,confirmed))throw new IllegalStateException("Открыто другое задание.");dialog.close();
            if(queue) {
                var result=data.queueBulkManual(DemoSession.user(),id,job.selectionToken());
                AppNotifications.registerEventWithToast(DemoNotificationService.Kind.SUCCESS,"Передано на ручной разбор","Операций: "+result.queued()+". История и аудит сохранены. Сотрудник: "+DemoSession.user().fullName()+". Задание: "+id);refresh();
            }else {
                var authorized=jobs.execution().authorize(DemoSession.user(),id,job.selectionToken());
                if("RUNNING".equals(authorized.status()))execute();else refresh();
            }
        }));UiParts.openDialog(this,dialog);
    }
    private void execute() {
        if(!executing.compareAndSet(false,true))return;
        var user=DemoSession.user();String job=id;var ui=UI.getCurrent();long employee=generation;
        ui.setPollInterval(1000);
        Thread.ofVirtual().name("matching-bulk-execute").start(() -> {
            try {jobs.execution().execute(user,job,executing::get);}
            catch(RuntimeException error){failure.set(error.getMessage());}
            finally {
                executing.set(false);
                if(ui.isAttached())ui.access(() -> {if(DemoSession.employeeGeneration()==employee&&Objects.equals(DemoSession.user(),user)&&Objects.equals(id,job))run(() -> {
                    if(isAttached())refresh();var result=jobs.execution().progress(user,job);
                    if(result!=null&&"COMPLETED".equals(result.status()))AppNotifications.registerEventWithToast(DemoNotificationService.Kind.SUCCESS,"Автопривязка выполнена","Привязано: "+result.applied()+" · обработано: "+result.processed()+" · сотрудник: "+user.fullName()+" · задание: "+job);
                    else if(result!=null&&!"RUNNING".equals(result.status()))AppNotifications.registerEventWithToast(DemoNotificationService.Kind.WARNING,"Автопривязка остановлена",executionText(result)+" · сотрудник: "+user.fullName()+" · задание: "+job+(result.reason()==null?"":" · "+result.reason()));
                    else if(failure.get()!=null)AppNotifications.registerEventWithToast(DemoNotificationService.Kind.ERROR,"Выполнение прервано","Откройте сохранённое задание и проверьте журнал. Сотрудник: "+user.fullName()+". Задание: "+job);
                });});
            }
        });refresh();
    }
    private Button action(String title,Runnable command) {
        String css=title.equals("На ручной разбор")?"warning":List.of("Найти привязки","Привязать выбранные","Подтвердить").contains(title)?"primary":"secondary";
        var icon=switch(title){case "Найти привязки" -> com.vaadin.flow.component.icon.VaadinIcon.SEARCH;case "Привязать выбранные" -> com.vaadin.flow.component.icon.VaadinIcon.LINK;case "На ручной разбор" -> com.vaadin.flow.component.icon.VaadinIcon.EXCLAMATION_CIRCLE_O;default -> null;};
        return icon==null?UiParts.button("app-action app-action--"+css,title,() -> run(command)):UiParts.iconButton("app-action app-action--"+css,title,icon,false,() -> run(command));
    }
    private void run(Runnable command) {try{command.run();}catch(IllegalArgumentException|IllegalStateException error){progress.setText(error.getMessage());AppNotifications.warning("Действие не выполнено",error.getMessage());}}
    static String status(String value) {return switch(value){case "PREPARING" -> "подготовка";case "READY" -> "готов";case "RUNNING" -> "выполнение";case "COMPLETED" -> "завершено";case "CANCELLED" -> "отменено";case "PARTIALLY_COMPLETED" -> "частично завершено";case "REQUIRES_REVIEW" -> "требуется новый предпросмотр";case "INTERRUPTED" -> "прервано";case "FAILED" -> "техническая ошибка";case "APPLIED" -> "привязано";case "SKIPPED" -> "без изменения";default -> value;};}
}
