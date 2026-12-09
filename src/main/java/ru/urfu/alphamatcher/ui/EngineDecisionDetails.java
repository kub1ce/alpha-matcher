package ru.urfu.alphamatcher.ui;

import com.vaadin.flow.component.html.Div;
import ru.urfu.alphamatcher.demo.DemoDataService;
import ru.urfu.alphamatcher.experiment.MatchingModel.Decision;
import ru.urfu.alphamatcher.matching.DecisionSnapshot;

final class EngineDecisionDetails {
    private EngineDecisionDetails() { }
    static Div render(Decision decision, DemoDataService data) {
        return decision==null ? UiParts.div("analysis-view",UiParts.text("muted","Анализ ещё не выполнен."))
                : AnalysisDetails.render(DecisionSnapshot.capture(decision,null));
    }
}
