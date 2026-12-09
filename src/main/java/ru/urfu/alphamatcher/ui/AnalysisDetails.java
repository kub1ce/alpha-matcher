package ru.urfu.alphamatcher.ui;

import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.html.Div;
import java.util.Map;
import ru.urfu.alphamatcher.matching.DecisionSnapshot;

/** Employee presentation only. All checks and numeric results originate in engine evidence. */
final class AnalysisDetails {
    private AnalysisDetails() { }
    static String label(Object value) {
        if(value==null) return "не определено";
        String key=value.toString();
        return switch(key) {
            case "SAFE" -> "Можно предложить договор"; case "REVIEW" -> "Требуется ручная проверка";
            case "NO_CONTRACT" -> "Договор не найден"; case "SKIPPED" -> "Операция пропущена";
            case "ALREADY_MANUAL" -> "Уже в ручном разборе";
            case "PASS", "VALID" -> "Пройдена"; case "FAIL", "INVALID" -> "Не пройдена";
            case "NOT_RUN", "NOT_PERFORMED" -> "Не выполнялась";
            case "NOT_APPLICABLE" -> "Неприменима"; case "UNKNOWN" -> "Не определено";
            case "AMBIGUOUS" -> "Неоднозначно"; case "COMPLETE" -> "Полный";
            case "INCOMPLETE" -> "Неполный";
            case "REQUIRED" -> "Обязательная проверка"; case "ADVISORY" -> "Предупреждение";
            case "INFORMATION" -> "Информация";
            case "CONTRACT" -> "Договор"; case "AGREEMENT" -> "Соглашение";
            case "INVOICE" -> "Счёт"; case "REPORT" -> "Отчёт"; case "REGISTRY" -> "Реестр";
            case "ACT" -> "Акт"; case "LETTER" -> "Письмо"; case "DECLARATION" -> "Декларация";
            case "ORDER" -> "Платёжное поручение";
            case "PERSON" -> "Физическое лицо"; case "ORGANIZATION" -> "Организация";
            case "ENTREPRENEUR" -> "Предприниматель"; case "BRANCH" -> "Филиал";
            case "PAYMENT_TOTAL" -> "Сумма платежа"; case "TOTAL_TEXT" -> "Сумма в тексте";
            case "TAX_BASE" -> "База НДС"; case "VAT" -> "Сумма НДС";
            case "RUB" -> "руб."; case "INCLUDED" -> "В том числе НДС";
            case "ADDED" -> "НДС сверх базы";
            case "AFFIRMED" -> "Утверждение в тексте"; case "NEGATED" -> "Отрицание";
            case "CORRECTION" -> "Исправление"; case "HISTORICAL" -> "Историческая ссылка";
            case "QUOTED" -> "Цитата";
            case "PAYER" -> "Плательщик"; case "RECIPIENT" -> "Получатель";
            case "THIRD_PARTY" -> "Третье лицо"; case "BENEFICIARY" -> "Выгодоприобретатель";
            case "TOURIST" -> "Турист"; case "STUDENT" -> "Обучающийся"; case "LAWYER" -> "Адвокат";
            case "AGENT" -> "Агент"; case "PRINCIPAL" -> "Принципал";
            case "COMMISSIONER" -> "Комиссионер"; case "COMMITTENT" -> "Комитент";
            case "BORROWER" -> "Заёмщик"; case "LENDER" -> "Кредитор";
            case "SURETY" -> "Поручитель"; case "GUARANTOR" -> "Гарант";
            case "LESSEE" -> "Лизингополучатель"; case "LESSOR" -> "Лизингодатель";
            case "TENANT" -> "Арендатор"; case "LANDLORD" -> "Арендодатель";
            case "REPRESENTATIVE" -> "Представитель"; case "BRANCH_OF" -> "Филиал организации";
            case "PAID_FOR" -> "Оплата за участника"; case "SERVICE_FOR" -> "Получатель услуги";
            case "CONTRACT_PARTY" -> "Сторона договора";
            case "purpose" -> "Назначение платежа";
            case "UNSPECIFIED" -> "Не уточнён"; case "LOAN" -> "Займа";
            case "CREDIT" -> "Кредитный"; case "LEASING" -> "Лизинга";
            case "AGENCY" -> "Агентский"; case "COMMISSION" -> "Комиссии";
            case "RENTAL" -> "Аренды"; case "EDUCATION" -> "Обучения";
            case "SUPPLY" -> "Поставки"; case "SERVICES" -> "Услуг";
            default -> key;
        };
    }
    private static Div section(Div parent,String title) {
        Div d=UiParts.div("analysis-section",UiParts.text("report-section-title",title)); parent.add(d);return d;
    }
    private static void line(Div d,String caption,Object value) {
        d.add(UiParts.text("analysis-line",caption+": "+(value==null?"не определено":value)));
    }
    static Div render(DecisionSnapshot s) {
        Div root=UiParts.div("analysis-view");
        Div summary=section(root,s.status()==null?"Результат разбора":label(s.status()));
        if(s.original()!=null)line(summary,"Исходное назначение",s.original());
        if(s.status()==null) summary.add(UiParts.text("muted","Показаны признаки текста и формальные проверки. Договоры и участники по базе данных не проверялись; финансовое решение не принималось."));
        else {
            line(summary,"Предложенный договор (ID)",s.proposedContractId());
            line(summary,"Найденные договоры (ID)",s.candidateIds().isEmpty()?"нет":s.candidateIds());
            summary.add(UiParts.text("muted","Предложение не является выполненной привязкой. Невыполненные проверки не считаются пройденными."));
            for(var finding:s.diagnostics())if(finding.impact()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.Impact.REQUIRED
                    && finding.state()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.FAIL)
                summary.add(UiParts.text("analysis-warning",reason(finding.reason())));
            if(s.status()==ru.urfu.alphamatcher.experiment.MatchingModel.Status.SAFE)
                summary.add(UiParts.text("analysis-line","Обязательные проверки пройдены: единственный подходящий договор, согласованные участники и полное сопоставление. Предупреждения приведены отдельно ниже."));
        }
        var p=s.payment();
        Div docs=section(root,"Документы и даты");
        if(p.documents().isEmpty())line(docs,"Документы","не обнаружены");
        for(var d:p.documents()) {
            Div item=UiParts.div("analysis-item");docs.add(item);
            line(item,label(d.kind()),d.surface());
            line(item,"Тип",label(d.type()));
            line(item,"Номер",d.number());line(item,"Проверка номера",label(d.numberState()));
            if(d.numberAlternatives().size()>1)line(item,"Варианты номера",String.join("; ",d.numberAlternatives()));
            if(d.date()!=null)line(item,"Дата этого документа",d.date().surface()+" → "+value(d.date().value())+"; "+label(d.date().state()));
            else line(item,"Дата этого документа","не указана");
        }
        Div parties=section(root,"Участники, ФИО и текстовые роли");
        for(var person:p.participants())line(parties,label(person.kind()),person.surface());
        for(var n:s.names()) {
            line(parties,"ФИО в исходном тексте",n.surface());
            line(parties,"Основная гипотеза именительного падежа",displayName(n.primary()));
            if(n.alternatives().size()>1)parties.add(new Details("Другие гипотезы ФИО ("+n.alternatives().size()+")",
                    UiParts.text("analysis-line",String.join("; ",n.alternatives().stream().map(a->displayName(a.canonical())).toList()))));
            for(String limitation:n.limitations())parties.add(UiParts.text("muted",limitation));
            if(!n.complete())parties.add(UiParts.text("analysis-warning","Перебор гипотез неполон; однозначность не подтверждена."));
        }
        for(var role:p.roles())line(parties,"Текстовая роль",label(role.role())+"; "+value(role.participant())+"; "+label(role.context())+"; основание: "+role.evidence());
        parties.add(UiParts.text("muted","Текстовая роль и гипотеза ФИО сами по себе не подтверждают личность или банковскую роль. Инициалы не раскрываются."));
        Div inns=section(root,"ИНН: извлечение и формальная проверка");
        if(p.innValues().isEmpty())line(inns,"ИНН","не обнаружены");
        for(var inn:p.innValues()) {
            Div item=UiParts.div("analysis-item");inns.add(item);
            line(item,"Исходное значение",inn.surface());line(item,"Извлечённое значение",inn.normalized());
            line(item,"Длина",inn.normalized().length());line(item,"Формат",label(inn.format()));
            line(item,"Контрольная сумма",label(inn.checksum()));
            if(inn.format()!=ru.urfu.alphamatcher.experiment.PaymentDetails.State.VALID)
                item.add(UiParts.text("analysis-warning","Допустимы 10 или 12 цифр без посторонних символов. При некорректном формате проверка контрольной суммы не выполняется."));
            for(int i=0;i<inn.actualDigits().size();i++)line(item,"Контрольная цифра "+(inn.normalized().length()==12?11+i:10),
                    "фактическая "+inn.actualDigits().get(i)+", расчётная "+(i<inn.calculatedDigits().size()?inn.calculatedDigits().get(i):"не рассчитана"));
            line(item,"Принадлежность по тексту",inn.participant());
        }
        Div money=section(root,"Периоды, суммы и НДС");
        for(var period:p.periods())line(money,"Период",period.surface()+" → "+value(period.from())+" - "+value(period.to())+"; "+label(period.state()));
        for(var amount:p.amounts())line(money,label(amount.kind()),amount.surface()+" → "+value(amount.value())+"; валюта: "+label(amount.currency())+"; формат: "+label(amount.format()));
        for(var tax:p.taxes())line(money,"НДС",tax.surface()+"; "+(tax.exempt()?"без НДС":label(tax.mode())+"; ставка: "+(tax.rate()==null?"не указана":tax.rate()+"%")+"; сумма: "+(tax.amount()==null?"не указана":value(tax.amount().value()))));
        Div checks=section(root,"Проверки, предупреждения и неопределённости");
        var groups=new java.util.EnumMap<ru.urfu.alphamatcher.experiment.DiagnosticFinding.Impact,Div>(ru.urfu.alphamatcher.experiment.DiagnosticFinding.Impact.class);
        for(var impact:ru.urfu.alphamatcher.experiment.DiagnosticFinding.Impact.values()) {
            Div items=UiParts.div("analysis-checks");groups.put(impact,items);
            long count=s.diagnostics().stream().filter(f->f.impact()==impact).count();
            if(count>0) {
                var group=new Details(label(impact)+" ("+count+")",items);
                group.setOpened(impact==ru.urfu.alphamatcher.experiment.DiagnosticFinding.Impact.REQUIRED
                        || s.diagnostics().stream().anyMatch(f->f.impact()==impact && f.state()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.FAIL));
                checks.add(group);
            }
        }
        for(var f:s.diagnostics()) {
            Div item=UiParts.div("analysis-item analysis-state-"+f.state().name().toLowerCase());groups.get(f.impact()).add(item);
            item.add(UiParts.text("detail-label-strong",checkName(f.code())));
            line(item,label(f.impact()),label(f.state()));line(item,"Объект",entity(f.subject()));
            String explanation=f.code().equals("CONTRACT_NUMBER")
                    && (f.state()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.PASS || f.state()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.FAIL)
                    ? f.state()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.PASS
                        ? "Номер договора совпадает с поддерживаемым прочтением ссылки из назначения."
                        : "Номер договора не подтверждён поддерживаемыми прочтениями ссылки из назначения."
                    : reason(f.reason());
            item.add(UiParts.text("analysis-line",explanation));
            var captions=Map.ofEntries(Map.entry("base","База расчёта"),Map.entry("rate","Ставка (%)"),
                    Map.entry("formula","Формула"),Map.entry("expected","Расчётное значение"),Map.entry("actual","Фактическое значение"),
                    Map.entry("delta","Разница"),Map.entry("rounding","Округление"),Map.entry("currency","Валюта"),
                    Map.entry("financialRoleConfirmed","Финансовая роль подтверждена"),Map.entry("identityConfirmed","Подтверждённые стороны договора"),
                    Map.entry("thirdPartyConfirmed","Третье лицо подтверждено"),Map.entry("clientIds","Найденные клиенты (ID)"),
                    Map.entry("candidateIds","Договоры (ID)"),Map.entry("candidateId","Договор (ID)"),
                    Map.entry("completeness","Полнота поиска клиентов"),Map.entry("clientSearchComplete","Поиск клиентов завершён"),
                    Map.entry("textDate","Дата в назначении"),Map.entry("databaseDate","Дата договора в базе"),
                    Map.entry("amountRub","Банковская сумма (руб.)"),Map.entry("bankAmount","Банковская сумма"),Map.entry("textAmount","Сумма в назначении"),
                    Map.entry("textRole","Роль в тексте"),Map.entry("participant","Участник"),Map.entry("payerRelation","Отношение к плательщику"),
                    Map.entry("bankRoleHint","Предполагаемая банковская роль"),Map.entry("confirmedContractRoles","Подтверждённые договорные роли"),
                    Map.entry("clientId","Клиент (ID)"),Map.entry("inn","ИНН стороны"),Map.entry("clientInn","ИНН клиента"),
                    Map.entry("name","Наименование стороны"),Map.entry("clientName","Наименование клиента"),Map.entry("contractNumber","Номер договора"));
            for(var e:captions.entrySet())if(f.facts().containsKey(e.getKey()))line(item,e.getValue(),human(f.facts().get(e.getKey())));
            item.add(new Details("Технические сведения проверки",UiParts.text("analysis-technical",f.code()+"; "+f.reason()+"; "+f.facts())));
        }
        if(s.search()!=null) {
            Div search=section(root,"Поиск договоров");line(search,"Полнота",label(s.search().completeness()));
            line(search,"Запрос прочитан полностью",s.search().queryFullyConsumed()?"да":"нет");
            if(s.search().diagnostic()!=null && s.search().diagnostic().matches("(?s).*[А-Яа-яЁё].*"))line(search,"Пояснение",s.search().diagnostic());
            line(search,"Необходимые признаки",searchKeys(s.search().requiredKeys()));
            line(search,"Проверенные признаки",searchKeys(s.search().searchedKeys()));
            search.add(new Details("Технические сведения поиска",UiParts.text("analysis-technical",s.search().toString())));
        }
        Div technical=UiParts.div("analysis-technical");
        line(technical,"Версия движка",s.engineVersion());line(technical,"Нормализованный текст",s.normalized());
        for(var c:s.checks())line(technical,c.code(),label(c.passed()?"PASS":"FAIL")+"; "+c.explanation());
        root.add(new Details("Технические сведения анализа",technical));
        return root;
    }
    private static String human(String value) {
        if("true".equals(value))return "да";
        if("false".equals(value))return "нет";
        if("null".equals(value))return "не определено";
        if("[]".equals(value))return "нет";
        if("SAME_PAYER".equals(value))return "Тот же плательщик";
        if("DIFFERENT_FROM_PAYER".equals(value))return "Другое лицо";
        // Presentation of enum names in recorded lists; no inference from these strings.
        return label(value).replace("PAYER","Плательщик").replace("RECIPIENT","Получатель");
    }
    private static String value(Object value) {return value==null?"не определено":value.toString();}
    private static String entity(String subject) {
        if(subject.startsWith("contract:")) {
            String[] parts=subject.split(":",3);
            return "Договор ID "+parts[1]+(parts.length>2?"; "+label(parts[2]):"");
        }
        return label(subject).replace("operation:","Операция ID ");
    }
    private static String checkName(String code) {
        return switch(code) {
            case "OPERATION_ELIGIBLE" -> "Допустимость операции";
            case "CONTRACT_ANALYSIS_COMPLETE" -> "Полнота разбора договора";
            case "INPUT_VALID" -> "Корректность входных данных";
            case "OPERATION_PARTIES" -> "Согласованность сторон операции";
            case "NO_THIRD_PARTY", "THIRD_PARTY_CONTEXT" -> "Оплата за третье лицо";
            case "SEARCH_KEYS" -> "Достаточность реквизитов поиска";
            case "CANDIDATE_SEARCH_COMPLETE", "DATABASE_SEARCH" -> "Полнота поиска договоров";
            case "CANDIDATE_ROWS_CONSISTENT" -> "Согласованность найденных данных";
            case "CANDIDATES_FOUND", "DOCUMENT_LOOKUP" -> "Найденные договоры";
            case "ABSENCE_EVIDENCE_COMPLETE" -> "Доказанность отсутствия договора";
            case "EXPLICIT_UNIQUE_CONTRACT" -> "Единственность подходящего договора";
            case "CONTRACT_NUMBER" -> "Совпадение номера договора";
            case "PARTY_PAYER" -> "Подтверждение плательщика";
            case "PARTY_RECIPIENT" -> "Подтверждение получателя";
            case "PURPOSE_INN" -> "Согласованность ИНН назначения";
            case "PURPOSE_NAMES" -> "Согласованность ФИО";
            case "PURPOSE_ORGANIZATIONS" -> "Согласованность организаций";
            case "ROLE_CLAIMS", "PARTICIPANT_ROLE_EVIDENCE", "ROLE_CONFIRMATION" -> "Подтверждение ролей участников";
            case "BENEFICIARY" -> "Подтверждение выгодоприобретателя";
            case "INN_LENGTH" -> "Длина ИНН"; case "INN_CHARACTERS", "INN_FORMAT" -> "Формат ИНН";
            case "INN_CHECKSUM", "INN_CHECK_DIGIT_10", "INN_CHECK_DIGIT_11", "INN_CHECK_DIGIT_12" -> "Контрольные цифры ИНН";
            case "INN_DATABASE_CLIENT" -> "Поиск клиента по ИНН";
            case "NAME_MORPHOLOGY" -> "Нормализация ФИО";
            case "VAT_ARITHMETIC" -> "Арифметика НДС"; case "VAT_LEGAL_POLICY" -> "Правовое основание НДС";
            case "VAT_TERMS", "VAT_PRESENT" -> "Сведения о НДС";
            case "CONTRACT_DATE_COMPARE" -> "Сравнение даты договора";
            case "BANK_AMOUNT", "BANK_AMOUNT_COMPARE" -> "Сумма банковского платежа";
            case "CANDIDATE_PARTY_DATA" -> "Сведения стороны договора";
            case "TEXT_ROLE" -> "Наблюдаемая текстовая роль";
            case "DECISION" -> "Итоговое решение";
            default -> "Проверка извлечённых сведений";
        };
    }
    private static String reason(String text) {
        String result=text;
        for(String code:java.util.List.of("OPERATION_ELIGIBLE","CONTRACT_ANALYSIS_COMPLETE","INPUT_VALID","OPERATION_PARTIES","NO_THIRD_PARTY","SEARCH_KEYS","CANDIDATE_SEARCH_COMPLETE","CANDIDATE_ROWS_CONSISTENT","CANDIDATES_FOUND","ABSENCE_EVIDENCE_COMPLETE","EXPLICIT_UNIQUE_CONTRACT","CONTRACT_NUMBER","PARTY_PAYER","PARTY_RECIPIENT","PURPOSE_INN","PURPOSE_NAMES","PURPOSE_ORGANIZATIONS","ROLE_CLAIMS","PARTICIPANT_ROLE_EVIDENCE","BENEFICIARY"))
            result=result.replace(code,checkName(code));
        for(String code:java.util.List.of("AFFIRMED","NEGATED","CORRECTION","HISTORICAL","QUOTED","INCOMPLETE","COMPLETE","UNKNOWN"))result=result.replace(code,label(code));
        return result.replace("запрет SAFE","запрет автоматической привязки").replace("новый запрет SAFE","новый запрет автоматической привязки")
                .replace("ASCII","0-9").replace("LOADED","«Загружена»").replace("PROCESSED","«Обработана»").replace("CANCELLED","«Отменена»")
                .replace("operation.amount_rub","суммой банковской операции").replace("contract.contract_date","датой договора в базе")
                .replace("contract_party","стороны договора").replace("operation_party","стороны операции")
                .replace("PAYER","Плательщик").replace("RECIPIENT","Получатель")
                .replace("contract_id","ID договора").replace("client_id","ID клиента");
    }
    private static String displayName(String value) {
        if(value==null)return "не определена";
        var text=new StringBuilder();boolean start=true;
        for(char c:value.toCharArray()) {text.append(start?Character.toUpperCase(c):c);start=Character.isWhitespace(c)||c=='-';}
        return text.toString();
    }
    private static String searchKeys(java.util.List<String> keys) {
        return keys.isEmpty()?"нет":String.join("; ",keys.stream().map(k->k.replaceFirst("^CONTRACT:","Номер договора: ")
                .replaceFirst("^INN:","ИНН: ").replaceFirst("^NAME:","ФИО: ").replaceFirst("^ORG:","Организация: ")).toList());
    }
}
