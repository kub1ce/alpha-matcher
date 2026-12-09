package ru.urfu.alphamatcher.ui;

import java.util.List;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RouterLink;
import ru.urfu.alphamatcher.demo.DemoClientService;
import ru.urfu.alphamatcher.demo.DemoDataService;
import ru.urfu.alphamatcher.demo.DemoOperationState;

@Route(value = "client/:id", layout = MainLayout.class)
@PageTitle("Карточка клиента - А.Выгодоприобретатель")
public class ClientDetailView extends Div implements BeforeEnterObserver {
    private final DemoDataService data;
    private final DemoClientService clients;
    private final DemoOperationState state;
    private final Div operationRows = UiParts.div("client-operation-rows");
    private final AppPagination pagination = new AppPagination(this::showOperationPage);
    private final Span operationCount=UiParts.text("contract-section-title","");
    private final Div contractRows=UiParts.div("client-contract-list");
    private final Span contractCount=UiParts.text("contract-section-title","");
    private final AppPagination contractPagination=new AppPagination(this::showContractPage);
    private int contractPage;
    private int operationPage;
    private String clientId;
    private String returnSource;

    public ClientDetailView(DemoDataService data, DemoClientService clients) {
        this.data = data;
        this.clients = clients;
        this.state = data.state();
        DemoStateUpdates.bind(this, state, this::refresh);
        setClassName("client-detail-page app-page");
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        String id = event.getRouteParameters().get("id").orElse("");
        String source = event.getLocation().getQueryParameters().getParameters()
                .getOrDefault("from", List.of()).stream().findFirst().orElse(null);
        clientId = id;
        returnSource = source;
        operationPage = 0;
        contractPage = 0;
        refresh();
    }

    private void refresh() {
        data.readMatchingSnapshot(()->{refreshSnapshot();return null;});
    }
    private void refreshSnapshot() {
        if (clientId == null) return;
        String id = clientId;
        String source = returnSource;
        int previousPage = operationPage;
        removeAll();
        DemoDataService.Party party = data.client(id, state);
        if (party == null) {
            add(UiParts.div("client-hero", back(source),
                    UiParts.div("client-heading", UiParts.text("registry-title", "Клиент не найден"),
                            UiParts.text("muted", "Участник с ID " + id + " не найден."))));
            return;
        }
        clientId = id;
        add(hero(party, source), contractsSection(party), operationsSection());
        showOperationPage(previousPage);
    }

    private Div hero(DemoDataService.Party party, String source) {
        Div title = UiParts.div("client-title-line", UiParts.text("client-title", party.name()),
                UiParts.text("contract-id-chip", party.id()),
                UiParts.text("contract-id-chip", party.type()));
        Div status = UiParts.div("client-status-line", UiParts.text(party.bankClient()
                ? "status processed" : "client-external-badge",
                party.bankClient() ? "Клиент банка" : "Внешний контрагент"));
        Div summary = UiParts.div("client-heading", title, status,
                UiParts.div("client-identity", UiParts.text("muted", "ИНН:"),
                        UiParts.text("client-inn", value(party.inn()))));
        if (party.bankClient() && !party.pin().isBlank()) summary.add(UiParts.div("client-identity",
                UiParts.text("muted", "PIN:"), UiParts.text("", party.pin())));
        Div details = UiParts.div("client-requisites");
        if (!party.account().isBlank()) details.add(requisite("Расчётный счёт", party.account()));
        if (!party.bic().isBlank()) details.add(requisite("БИК / Код отделения", party.bic()));
        com.vaadin.flow.component.checkbox.Checkbox listed = new com.vaadin.flow.component.checkbox.Checkbox(
                "В перечне экстремистов и террористов");
        listed.setValue(party.terroristOrExtremistListed());
        listed.setReadOnly(true);
        details.add(listed);
        return UiParts.div("client-hero", UiParts.div("client-hero-top", back(source), summary), details);
    }

    private Div requisite(String label, String value) {
        return UiParts.div("client-requisite", UiParts.text("muted", label), UiParts.text("", value));
    }

    private RouterLink back(String source) {
        RouterLink link = ClientNavigation.back(source);
        link.add(VaadinIcon.ARROW_LEFT.create());
        link.setClassName("detail-back");
        link.getElement().setAttribute("aria-label", "Вернуться на предыдущую страницу приложения");
        return link;
    }

    private Div contractsSection(DemoDataService.Party party) {
        showContractPage(contractPage);
        return UiParts.div("contract-section",UiParts.div("contract-section-header",contractCount),contractRows,contractPagination);
    }
    private void showContractPage(int requested) {
        if(clientId==null)return;
        var result=data.clientContractPage(clientId,state,requested,AppPagination.PAGE_SIZE);contractPage=result.page();
        contractRows.removeAll();contractCount.setText("Договоры участника ("+result.total()+")");
        contractPagination.update(result.total(),result.page());
        if(result.rows().isEmpty())contractRows.add(UiParts.text("contract-empty","Связанных договоров пока нет."));
        for (DemoClientService.RelatedContract item : result.rows()) {
            DemoDataService.Contract contract = item.contract();
            RouterLink link = new RouterLink(contract.id(), ContractDetailView.class,
                    new RouteParameters("id", contract.id()));
            link.setQueryParameters(QueryParameters.simple(
                    java.util.Map.of("from", "client/" + clientId)));
            link.setClassName("registry-reference");
            contractRows.add(UiParts.div("client-contract-card",
                    UiParts.div("client-contract-top", link, UiParts.text("contracts-date", contract.date())),
                    UiParts.text("client-contract-subject", contract.name()),
                    UiParts.div("client-contract-meta", UiParts.text("", "Роль: " + String.join(", ", item.roles())),
                            UiParts.text("", "Плат.: " + contract.payer() + " · Получ.: " + contract.recipient()))));
        }
    }

    private Div operationsSection() {
        Div header = UiParts.div("client-operation-grid contracts-header",
                UiParts.text("", "Референс"), UiParts.text("", "Дата"),
                UiParts.text("", "Плательщик → Получатель"), UiParts.text("", "Роль"),
                UiParts.text("", "Сумма"), UiParts.text("", "Договор"),
                UiParts.text("", "Состояние"));
        Div table = UiParts.div("client-operations-table",
                UiParts.div("client-operation-viewport", header, operationRows), pagination);
        return UiParts.div("contract-section", UiParts.div("contract-section-header",operationCount), table);
    }

    private void showOperationPage(int requested) {
        var result=clients.operationPage(clientId,state,requested,AppPagination.PAGE_SIZE);
        operationPage = result.page();
        operationCount.setText("Операции с участием клиента ("+result.total()+")");
        operationRows.removeAll();
        if (result.rows().isEmpty()) operationRows.add(UiParts.text("contract-empty",
                "Операций с участием клиента пока нет."));
        for (DemoClientService.RelatedOperation item : result.rows())
            operationRows.add(operationRow(item));
        pagination.update(result.total(), operationPage);
    }

    private Div operationRow(DemoClientService.RelatedOperation item) {
        DemoDataService.Operation operation = item.operation();
        RouterLink link = OperationNavigation.link(operation.id(), operation.id(),
                "client/" + clientId);
        link.setClassName("registry-reference");
        String contractId=clients.relatedContractId(operation,state);
        RouterLink contract = contractId.isEmpty() ? null : new RouterLink(contractId,
                ContractDetailView.class, new RouteParameters("id", contractId));
        if (contract != null) {
            contract.setClassName("registry-contract-link");
            contract.setQueryParameters(QueryParameters.simple(
                    java.util.Map.of("from", "client/" + clientId)));
        }
        return UiParts.div("client-operation-grid client-operation-row", link,
                UiParts.text("contracts-date", operation.date()),
                UiParts.div("clients-operation-parties", UiParts.text("", operation.payer().name()),
                        UiParts.text("muted", "→ " + operation.recipient().name())),
                UiParts.text("client-role", String.join(", ", item.roles())),
                UiParts.text("registry-amount", operation.amountText()),
                contract == null ? UiParts.text("registry-no-contract", "Не привязан") : contract,
                UiParts.text(contract == null ? "status unprocessed" : "status processed",
                        contract == null ? "Не обработана" : "Обработана"));
    }

    private static String value(String text) { return text == null || text.isBlank() ? "Не указано" : text; }
}
