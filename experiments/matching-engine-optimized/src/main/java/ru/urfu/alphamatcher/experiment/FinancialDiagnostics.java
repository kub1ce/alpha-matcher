package ru.urfu.alphamatcher.experiment;

import java.math.*;
import java.time.*;
import java.util.*;
import static ru.urfu.alphamatcher.experiment.DiagnosticFinding.*;
import static ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.*;
import static ru.urfu.alphamatcher.experiment.DiagnosticFinding.Impact.*;
import static ru.urfu.alphamatcher.experiment.MatchingModel.*;

/** Explains recorded parser, SQL and rule outputs; never runs another parser or candidate search. */
public final class FinancialDiagnostics {
    private FinancialDiagnostics() { }
    private static DiagnosticFinding finding(String code,State state,String subject,String reason,Impact impact,Object... facts) {
        return new DiagnosticFinding(code,state,subject,DiagnosticFinding.facts(facts),reason,impact);
    }
    private static State formal(PaymentDetails.State s) {
        return switch(s){case VALID->PASS;case INVALID->FAIL;case AMBIGUOUS->UNKNOWN;case NOT_PERFORMED->NOT_RUN;};
    }
    public static List<DiagnosticFinding> parsing(PurposeParser.Features f) {
        var out=new ArrayList<DiagnosticFinding>();var p=f.paymentDetails();
        out.add(finding("PARSER_COMPLETENESS",f.contractAnalysis()==PurposeParser.Completeness.COMPLETE?PASS:UNKNOWN,"purpose",
                "Полнота синтаксического анализа договорных ссылок; не подтверждение финансовых фактов",INFORMATION,"scope","CONTRACT_REFERENCES","completeness",f.contractAnalysis(),"issues",f.issues()));
        if(p.innValues().isEmpty())out.add(finding("INN_PRESENT",UNKNOWN,"purpose","ИНН не обнаружен; отсутствие корректного ИНН не доказывает отсутствие клиента",REQUIRED));
        for(var i:p.innValues()) {
            String v=i.normalized();
            out.add(finding("INN_LENGTH",v.length()==10||v.length()==12?PASS:FAIL,i.surface(),"Допустимы 10 или 12 цифр",REQUIRED,"length",v.length(),"normalized",v,"raw",i.surface()));
            out.add(finding("INN_CHARACTERS",v.matches("[0-9]+")?PASS:FAIL,i.surface(),"После удаления разделителей допускаются только ASCII-цифры",REQUIRED,"normalized",v));
            out.add(finding("INN_FORMAT",formal(i.format()),i.surface(),"Синтаксис не подтверждает существование и принадлежность ИНН",REQUIRED,"owner",i.participant()));
            if(i.actualDigits().isEmpty())out.add(finding("INN_CHECKSUM",NOT_RUN,i.surface(),"Контрольные цифры не вычислялись: формат не поддерживается",REQUIRED));
            else {
                for(int n=0;n<i.actualDigits().size();n++)out.add(finding("INN_CHECK_DIGIT_"+(v.length()==10?10:11+n),
                        i.actualDigits().get(n).equals(i.calculatedDigits().get(n))?PASS:FAIL,i.surface(),
                        "Фактическое вычисление Inn.inspect: sum(digit*weight) % 11 % 10",REQUIRED,"actual",i.actualDigits().get(n),"calculated",i.calculatedDigits().get(n),"performed",true));
                out.add(finding("INN_CHECKSUM",formal(i.checksum()),i.surface(),"Все контрольные разряды и запрет нулевого ИНН; существование в ФНС не проверялось",REQUIRED,
                        "actual",i.actualDigits(),"calculated",i.calculatedDigits()));
            }
        }
        for(var n:f.names())out.add(finding("NAME_MORPHOLOGY",n.morphology().complete()&&n.morphology().structure().equals("FULL_NAME")&&n.morphology().keys().size()==1?PASS:UNKNOWN,n.surface(),
                "Грамматическая нормализация; гипотеза и round-trip не являются идентификацией",INFORMATION,
                "structure",n.morphology().structure(),"primary",n.morphology().primary(),"alternatives",n.morphology().alternatives(),
                "uniqueCanonicalHypothesis",n.morphology().structure().equals("FULL_NAME")&&n.morphology().keys().size()==1,"complete",n.morphology().complete(),"limitations",n.morphology().limitations()));
        for(var d:p.documents()) {
            out.add(finding("DOCUMENT_NUMBER",formal(d.numberState()),d.surface(),"Наблюдаемое значение и альтернативы границы номера",INFORMATION,
                    "kind",d.kind(),"type",d.type(),"raw",d.numberSurface(),"normalized",d.number(),"alternatives",d.numberAlternatives(),"span",d.start()+":"+d.end(),"coordinates","ORIGINAL_UTF16"));
            out.add(finding("DOCUMENT_DATE",d.date()==null?NOT_RUN:formal(d.date().state()),d.surface(),d.date()==null?"Дата не указана; календарная проверка не выполнялась"
                    :"Календарная проверка без догадки о веке, исправлении слов или признании необычного года ошибкой",INFORMATION,
                    "raw",d.date()==null?null:d.date().surface(),"date",d.date()==null?null:d.date().value()));
            if(d.kind()!=PaymentDetails.DocumentKind.CONTRACT)out.add(finding("DOCUMENT_FINANCIAL_KEY",NOT_APPLICABLE,d.surface(),
                    "Схема хранит договоры; правовое и справочное соответствие этого типа документа договору не установлено. Отдельный поиск документа не выполнялся",INFORMATION,"kind",d.kind()));
        }
        for(var period:p.periods()) {
            String from=period.from(),to=period.to();
            if(period.state()==PaymentDetails.State.VALID) {
                if(period.kind().equals("MONTH")){var m=YearMonth.parse(from);from=m.atDay(1).toString();to=m.atEndOfMonth().toString();}
                if(period.kind().equals("YEAR")){from=period.from()+"-01-01";to=period.to()+"-12-31";}
            }
            out.add(finding("PERIOD_CALENDAR",formal(period.state()),period.surface(),"Календарные границы периода; дата документа и дата банковской операции проверяются отдельно",INFORMATION,"kind",period.kind(),"from",from,"to",to));
            out.add(finding("PERIOD_BUSINESS_POLICY",NOT_APPLICABLE,period.surface(),"Политика допустимого срока, будущего периода и просрочки не задана",INFORMATION));
        }
        for(var money:p.amounts())out.add(finding("AMOUNT_DECIMAL",formal(money.format()),money.surface(),money.format()==PaymentDetails.State.VALID?"Десятичная сумма BigDecimal без двоичного округления":"Некорректная группировка или точность суммы; числовой префикс не принят за полное значение",INFORMATION,"value",money.value(),"kind",money.kind(),"currency",money.currency()));
        tax(p,out);
        for(var role:p.roles())out.add(finding("TEXT_ROLE",role.participant()==null?UNKNOWN:PASS,role.evidence(),
                "Текстовая роль не устанавливает банковскую или договорную роль",INFORMATION,"role",role.role(),"participant",role.participant(),"certainty",role.certainty(),"bankRoleHint",role.bankRoleHint(),"context",role.context(),"financiallyConfirmed",false));
        return List.copyOf(out);
    }
    private static void tax(PaymentDetails p,List<DiagnosticFinding> out) {
        if(p.taxes().isEmpty())out.add(finding("VAT_PRESENT",UNKNOWN,"purpose","НДС не обнаружен; отсутствие упоминания не является освобождением",INFORMATION));
        for(var t:p.taxes()) {
            out.add(finding("VAT_LEGAL_POLICY",NOT_RUN,t.surface(),"Юридическая действительность ставки/освобождения не проверялась: налоговый режим, дата реализации и правовое основание не установлены",INFORMATION));
            out.add(finding("VAT_TERMS",PASS,t.surface(),t.exempt()?"Явно указано освобождение; правовое основание не проверялось":"Наблюдаемые ставка, сумма и способ включения НДС",INFORMATION,
                    "exempt",t.exempt(),"rate",t.rate(),"amount",t.amount()==null?null:t.amount().value(),"mode",t.mode()));
            var bases=p.amounts().stream().filter(m->m.format()==PaymentDetails.State.VALID).filter(m->t.mode()==PaymentDetails.TaxMode.ADDED?m.kind().equals("TAX_BASE"):Set.of("TOTAL_TEXT","PAYMENT_TOTAL").contains(m.kind())).toList();
            String unavailable=t.exempt()?"Явное освобождение: арифметика неприменима":t.mode()==PaymentDetails.TaxMode.UNKNOWN?"Не установлен способ включения: НДС в сумме либо сверх базы"
                    :t.rate()==null?"Ставка отсутствует; из суммы НДС ставка не выводится":t.amount()==null?"Сумма НДС не указана":t.amount().format()!=PaymentDetails.State.VALID?"Формат суммы НДС некорректен"
                    :bases.size()!=1?"Не установлена единственная эквивалентная база / общая сумма":!bases.getFirst().currency().equals("UNKNOWN")&&!t.amount().currency().equals("UNKNOWN")&&!bases.getFirst().currency().equals(t.amount().currency())?"Сумма и НДС указаны в разных валютах; конвертация не выполняется":t.rate().signum()<0?"Недопустимая отрицательная ставка":t.rate().precision()>8||t.rate().scale()>4||bases.getFirst().value().precision()>32||t.amount().value().precision()>32?"Достигнут предел арифметики: 32 значащие цифры суммы, 8 значащих цифр и 4 знака дробной части ставки; значения сохранены без округления":null;
            if(unavailable!=null) {out.add(finding("VAT_ARITHMETIC",t.exempt()?NOT_APPLICABLE:NOT_RUN,t.surface(),unavailable,ADVISORY,"mode",t.mode(),"baseCandidates",bases));continue;}
            BigDecimal base=bases.getFirst().value(),denominator=t.mode()==PaymentDetails.TaxMode.INCLUDED?new BigDecimal("100").add(t.rate()):new BigDecimal("100");
            BigDecimal expected=base.multiply(t.rate()).divide(denominator,2,RoundingMode.HALF_UP),actual=t.amount().value(),delta=actual.subtract(expected);
            out.add(finding("VAT_ARITHMETIC",delta.signum()==0?PASS:FAIL,t.surface(),
                    "Арифметическое сравнение; предупреждение не вводит новый запрет SAFE и не подтверждает законность ставки",ADVISORY,
                    "base",base,"rate",t.rate(),"actual",actual,"expected",expected,"delta",delta,"rounding","scale=2 HALF_UP",
                    "currency",bases.getFirst().currency(),"formula",t.mode()==PaymentDetails.TaxMode.INCLUDED?"T*r/(100+r)":"B*r/100"));
        }
    }
    private static final List<String> CHECK_INVENTORY=List.of("OPERATION_ELIGIBLE","CONTRACT_ANALYSIS_COMPLETE","INPUT_VALID","OPERATION_PARTIES","NO_THIRD_PARTY","SEARCH_KEYS","CANDIDATE_SEARCH_COMPLETE","CANDIDATE_ROWS_CONSISTENT","CANDIDATES_FOUND","ABSENCE_EVIDENCE_COMPLETE","EXPLICIT_UNIQUE_CONTRACT","CONTRACT_NUMBER","PARTY_PAYER","PARTY_RECIPIENT","PURPOSE_INN","PURPOSE_NAMES","PURPOSE_ORGANIZATIONS","ROLE_CLAIMS","PARTICIPANT_ROLE_EVIDENCE","BENEFICIARY");
    public static List<DiagnosticFinding> decision(Operation op,PurposeParser.Features f,CandidateSearch.Result search,List<Check> checks,Status status,List<DiagnosticFinding> roleEvidence) {
        var out=new ArrayList<>(parsing(f));var actual=new LinkedHashMap<String,Check>();checks.forEach(c->actual.put(c.code(),c));
        String failed=checks.stream().filter(c->!c.passed()).map(Check::code).findFirst().orElse("нет");
        for(String code:CHECK_INVENTORY) {
            var c=actual.get(code);
            out.add(finding(code,c==null?NOT_RUN:c.passed()?PASS:FAIL,"operation:"+op.id(),c==null?
                    "В этой ветви решения проверка не выполнялась; первый непройденный этап: "+failed:checkReason(c),REQUIRED));
        }
        boolean sqlNotRun=status==Status.SKIPPED||search.evidence().origin()==CandidateSearch.Origin.DECLARED_FIXTURE
                ||search.evidence().origin()==CandidateSearch.Origin.JDBC&&search.evidence().searchedKeys().isEmpty();
        out.add(finding("DATABASE_SEARCH",sqlNotRun?NOT_RUN:CandidateSearch.complete(f,search.evidence())?PASS:UNKNOWN,"operation:"+op.id(),
                status==Status.SKIPPED?"Операция пропущена; поиск кандидатов не требовался и не выполнялся":searchReason(search.evidence()),REQUIRED,
                "sourceDiagnostic",search.evidence().diagnostic(),"origin",search.evidence().origin(),"route",search.evidence().route(),"required",search.evidence().requiredKeys(),"searched",search.evidence().searchedKeys(),"bound",search.evidence().boundParameters(),"fullyConsumed",search.evidence().queryFullyConsumed(),"candidateIds",search.candidates().stream().map(Candidate::id).toList()));
        for(var i:f.paymentDetails().innValues()) {
            var lookup=search.clientLookup();
            var ids=lookup.clients().stream().filter(p->i.normalized().equals(p.effectiveInn())).map(Party::clientId).filter(Objects::nonNull).distinct().sorted().toList();
            boolean performed=lookup.searchedInns().contains(i.normalized());
            State state=!performed?NOT_RUN:lookup.completeness()!=PurposeParser.Completeness.COMPLETE?UNKNOWN:ids.isEmpty()?FAIL:PASS;
            out.add(finding("INN_DATABASE_CLIENT",state,i.surface(),!performed?"Поиск клиента по этому ИНН не выполнялся":
                    lookup.completeness()!=PurposeParser.Completeness.COMPLETE?"Клиентский поиск неполон; отсутствие и уникальность не доказаны":ids.isEmpty()?"Клиент не найден полным локальным поиском по ИНН; существование в ФНС не проверялось":"Найдены клиенты по ИНН; принадлежность текстовой роли проверяется отдельно",INFORMATION,
                    "clientIds",ids,"origin",lookup.origin(),"searchedInns",lookup.searchedInns(),"completeness",lookup.completeness()));
        }
        for(var d:f.paymentDetails().documents())if(d.kind()==PaymentDetails.DocumentKind.CONTRACT) {
            var candidates=search.candidates().stream().filter(c->d.numberAlternatives().stream().anyMatch(n->PurposeParser.number(n).equals(PurposeParser.number(c.number())))).toList();
            boolean searched=search.evidence().searchedKeys().stream().anyMatch(k->k.startsWith("CONTRACT:")&&d.numberAlternatives().stream().anyMatch(n->PurposeParser.number(n).equals(PurposeParser.number(k.substring(9)))));
            out.add(finding("DOCUMENT_LOOKUP",!searched?NOT_RUN:!CandidateSearch.complete(f,search.evidence())?UNKNOWN:candidates.isEmpty()?FAIL:PASS,d.surface(),
                    !searched?"Номер не участвовал в фактическом плане поиска":"Результат фактического поиска договоров; отсутствие считается только при полной выборке",INFORMATION,"referenceKeys",d.numberAlternatives().stream().map(PurposeParser::number).distinct().toList(),"candidateIds",candidates.stream().map(Candidate::id).toList()));
            if(candidates.isEmpty())out.add(finding("CONTRACT_DATE_COMPARE",NOT_RUN,d.surface(),
                    "Договор для этой документной ссылки не установлен; сравнение с датой БД не выполнялось",ADVISORY,
                    "textDate",d.date()==null?null:d.date().value(),"candidateIds",List.of()));
            for(var c:candidates)out.add(finding("CONTRACT_DATE_COMPARE",d.date()==null||d.date().state()!=PaymentDetails.State.VALID||c.contractDate()==null?NOT_RUN:
                    d.date().value().equals(c.contractDate().toString())?PASS:FAIL,d.surface(),
                    d.date()==null?"Дата документа в назначении отсутствует; сравнение не выполнялось":d.date().state()!=PaymentDetails.State.VALID?
                    "Дата документа некорректна или неоднозначна; сравнение с БД не выполнялось":c.contractDate()==null?
                    "contract.contract_date отсутствует; сравнение не выполнялось":"Сравнение даты документа с contract.contract_date; политика блокировки по расхождению не задана",ADVISORY,
                    "candidateId",c.id(),"textDate",d.date()==null?null:d.date().value(),"databaseDate",c.contractDate()));
        }
        out.add(finding("BANK_AMOUNT",op.amountRub()==null?UNKNOWN:PASS,"operation:"+op.id(),"Сумма банковской операции из operation.amount_rub",INFORMATION,"amountRub",op.amountRub(),"operationAt",op.operationAt()));
        var paymentTotals=f.paymentDetails().amounts().stream().filter(m->m.kind().equals("PAYMENT_TOTAL")).toList();
        for(var money:f.paymentDetails().amounts()) {
            boolean equivalent=money.kind().equals("PAYMENT_TOTAL")&&paymentTotals.size()==1&&money.format()==PaymentDetails.State.VALID&&money.currency().equals("RUB");
            var delta=op.amountRub()==null||money.value()==null?null:money.value().subtract(op.amountRub());
            State state=!equivalent?NOT_APPLICABLE:op.amountRub()==null?NOT_RUN:delta.signum()==0?PASS:FAIL;
            out.add(finding("BANK_AMOUNT_COMPARE",state,money.surface(),equivalent?
                    "Явная сумма платежа сопоставляется с operation.amount_rub; политика блокировки по расхождению не задана":
                    "Смысловая эквивалентность или валюта RUB не установлена: суммы документов, частичные оплаты и суммы в другой/неуказанной валюте не приравниваются к банковскому платежу",ADVISORY,
                    "textAmount",money.value(),"bankAmount",op.amountRub(),"delta",equivalent?delta:null,"kind",money.kind(),"textCurrency",money.currency(),"bankCurrency","RUB","equivalent",equivalent));
        }
        for(var c:search.candidates())for(var entry:c.parties().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            var party=entry.getValue();
            out.add(finding("CANDIDATE_PARTY_DATA",PASS,"contract:"+c.id()+":"+entry.getKey(),
                    "Фактически загруженные сведения стороны; наблюдение не заменяет проверку идентичности",INFORMATION,
                    "contractNumber",c.number(),"contractDate",c.contractDate(),"clientId",party.clientId(),"inn",party.inn(),"clientInn",party.clientInn(),"name",party.name(),"clientName",party.clientName(),
                    "lastName",party.lastName(),"firstName",party.firstName(),"middleName",party.middleName(),"activeRole",party.activeRole(),"origin",search.evidence().origin()));
        }
        out.addAll(roleEvidence);
        out.add(finding("DECISION",status==Status.SAFE?PASS:status==Status.REVIEW?UNKNOWN:NOT_APPLICABLE,"operation:"+op.id(),
                status==Status.SAFE?"Все действующие обязательные финансовые проверки выполнены; это предложение, не запись привязки":"Решение основано на выполненных проверках; невыполненные этапы не считаются пройденными",REQUIRED,
                "status",status,"firstFailed",failed,"candidateIds",search.candidates().stream().map(Candidate::id).toList()));
        return List.copyOf(out);
    }
    private static String checkReason(Check check) {
        return switch(check.code()) {
            case "CONTRACT_ANALYSIS_COMPLETE" -> check.passed()?"Синтаксический анализ явных договорных ссылок завершён":"Договорная ссылка разобрана не полностью; автоматическое предложение недопустимо";
            case "CANDIDATE_SEARCH_COMPLETE" -> check.passed()?"Все обязательные поисковые ключи проверены; полнота подтверждена":"Поиск неполон или его происхождение не подтверждено; единственность и отсутствие договора не доказаны";
            case "CANDIDATE_ROWS_CONSISTENT" -> check.passed()?"Каждому contract_id соответствует одна согласованная запись кандидата":"Для одного contract_id получены противоречащие записи";
            default -> check.explanation();
        };
    }
    private static String searchReason(CandidateSearch.Evidence evidence) {
        String reason=evidence.diagnostic();
        if(evidence.origin()==CandidateSearch.Origin.UNKNOWN)return "Происхождение и полнота поиска не подтверждены; результаты не доказывают отсутствие или единственность договора";
        if(evidence.origin()==CandidateSearch.Origin.DECLARED_FIXTURE)return "Объявлена полная конечная тестовая выборка; фактическое выполнение SQL не утверждается";
        if(reason.startsWith("NAME_VARIANT_LIMIT"))return "Достигнут предел вариантов нормализации ФИО; SQL не выполнялся";
        if(reason.startsWith("Parser or interpretation"))return "Достигнут предел разбора или трактовок; SQL не выполнялся";
        if(reason.startsWith("No executable"))return "Исполнимый план поиска не построен; SQL не выполнялся";
        if(reason.startsWith("A JDBC row"))return "Лимит строк JDBC может усечь выборку; полнота не подтверждена";
        if(reason.startsWith("Hydrated row"))return "Превышен предел загруженных строк; список кандидатов частичный";
        if(evidence.completeness()!=PurposeParser.Completeness.COMPLETE)return "Проверены только сохранённые ключи при неполном разборе; отсутствие и единственность не доказаны";
        return "Все запланированные ключи переданы в SQL, курсор прочитан до конца в пределах лимита строк";
    }
    static List<DiagnosticFinding> roles(Operation op,PurposeParser.Features f,CandidateSearch.Result search) {
        var out=new ArrayList<DiagnosticFinding>();
        op.parties().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->out.add(finding("BANK_ROLE",e.getValue().consistent()?PASS:FAIL,e.getKey(),
                "Фактическая роль operation_party; согласованность локальных идентификаторов",REQUIRED,"clientId",e.getValue().clientId(),"inn",e.getValue().effectiveInn(),"name",e.getValue().personKey())));
        boolean searchComplete=CandidateSearch.complete(f,search.evidence());
        for(var role:f.paymentDetails().roles()) {
            var owned=f.paymentDetails().innValues().stream().filter(i->role.participant()!=null&&role.participant().equals(i.participant())&&(role.participantStart()<0||role.participantStart()==i.participantStart())&&i.checksum()==PaymentDetails.State.VALID).toList();
            var possible=new ArrayList<String>();var confirmed=new ArrayList<String>();var confirmedRoles=new LinkedHashSet<String>();
            boolean conflict=false;
            for(var c:search.candidates())for(var e:c.parties().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                Party party=e.getValue();
                if(role.bankRoleHint()!=null && e.getKey().equals(role.role())) {
                    Party bankParticipant=op.parties().get(role.bankRoleHint());
                    if(!MatchingEngine.sameIdentity(bankParticipant,party))conflict=true;
                    else if(role.participant()==null) {confirmed.add(c.id()+":"+e.getKey()+":"+party.clientId()+":BANK_"+role.bankRoleHint());confirmedRoles.add(e.getKey());}
                }
                boolean name=role.participant()!=null&&(NameNormalizer.matches(role.participant(),party.personKey())||NameNormalizer.organizationKey(role.participant()).equals(party.organizationKey()));
                boolean identifier=owned.size()==1&&owned.getFirst().normalized().equals(party.effectiveInn());
                Party bank=op.parties().get(role.role());
                // Reuse the established bank-role identity proof, including identifiers on both sides.
                boolean bankIdentity=bank!=null&&bank.consistent()&&party.consistent()&&bank.effectiveInn().equals(party.effectiveInn())
                        &&(bank.clientId()==null||party.clientId()==null||bank.clientId().equals(party.clientId()))&&f.inns().contains(bank.effectiveInn());
                boolean trustedScope=owned.isEmpty()&&e.getKey().equals(role.role())&&bankIdentity;
                if(name)possible.add(c.id()+":"+e.getKey()+":"+party.clientId());
                if(name&&party.consistent()&&(identifier||trustedScope)){confirmed.add(c.id()+":"+e.getKey()+":"+party.clientId());confirmedRoles.add(e.getKey());}
                if(identifier&&party.consistent()&&!name&&!party.personKey().isEmpty())conflict=true;
            }
            boolean context=role.context()!=MentionContexts.Context.AFFIRMED||f.issues().stream().anyMatch(i->i.startsWith("UNRESOLVED_MENTION_CONTEXT"));
            Party payer=op.parties().get("PAYER");
            var lookup=search.clientLookup();
            var matchingClients=lookup.clients().stream().filter(p->owned.size()==1&&owned.getFirst().normalized().equals(p.effectiveInn())).toList();
            var identifiedClients=matchingClients.stream().filter(p->p.consistent()&&role.participant()!=null
                    &&(NameNormalizer.matches(role.participant(),p.personKey())||NameNormalizer.organizationKey(role.participant()).equals(p.organizationKey()))).toList();
            boolean lookupComplete=owned.size()==1&&lookup.completeness()==PurposeParser.Completeness.COMPLETE&&lookup.origin()!=CandidateSearch.Origin.UNKNOWN&&lookup.searchedInns().contains(owned.getFirst().normalized());
            boolean clientSearchIncomplete=owned.size()==1&&search.evidence().origin()==CandidateSearch.Origin.JDBC&&!lookupComplete;
            boolean ambiguousClient=lookupComplete&&matchingClients.size()>1;
            boolean clientIdentity=lookupComplete&&matchingClients.size()==1&&identifiedClients.size()==1;
            Party hinted=role.bankRoleHint()==null?null:op.parties().get(role.bankRoleHint());
            if(hinted!=null&&hinted.consistent()&&role.participant()!=null&&owned.size()==1&&!hinted.effectiveInn().equals(owned.getFirst().normalized()))conflict=true;
            boolean identity=!confirmed.isEmpty()||clientIdentity;
            String observedComparison=payer==null||owned.size()!=1?"UNKNOWN":owned.getFirst().normalized().equals(payer.effectiveInn())?"SAME_INN":"DIFFERENT_INN";
            String relation=!identity||ambiguousClient||payer==null||!payer.consistent()||owned.size()!=1?"UNKNOWN":observedComparison.equals("SAME_INN")?"SAME_PAYER":"DIFFERENT_FROM_PAYER";
            boolean thirdPartyConfirmed=searchComplete&&!context&&!ambiguousClient&&!clientSearchIncomplete&&role.role().equals("PAID_FOR")&&relation.equals("DIFFERENT_FROM_PAYER");
            boolean material=(role.participant()!=null||role.bankRoleHint()!=null)&&Set.of("PAID_FOR","CONTRACT_PARTY","AGENT","PRINCIPAL","COMMISSIONER","COMMITTENT","BORROWER","LENDER","SURETY","GUARANTOR","LESSEE","LESSOR","TENANT","LANDLORD","REPRESENTATIVE","PAYER","RECIPIENT","BENEFICIARY").contains(role.role());
            boolean direct=confirmedRoles.contains(role.role());
            State state=!searchComplete||context||ambiguousClient||clientSearchIncomplete?UNKNOWN:conflict?FAIL:role.role().equals("PAID_FOR")?
                    relation.equals("DIFFERENT_FROM_PAYER")?FAIL:relation.equals("SAME_PAYER")&&!confirmed.isEmpty()?PASS:UNKNOWN
                    :role.role().equals("CONTRACT_PARTY")?!confirmed.isEmpty()?PASS:UNKNOWN
                    :material?direct?PASS:confirmedRoles.isEmpty()?UNKNOWN:search.candidates().stream().anyMatch(c->c.parties().containsKey(role.role()))?FAIL:UNKNOWN
                    :identity?PASS:UNKNOWN;
            String reason=clientSearchIncomplete?"Поиск клиентов по ИНН не завершён; уникальная принадлежность участника не доказана":ambiguousClient?"Несколько клиентов с указанным ИНН; уникальная принадлежность участника не подтверждена":!searchComplete?"Поиск договоров неполон; финансовая роль не подтверждается по частичной выборке":context?"Отрицание, цитата, архивный или исправительный контекст не подтверждает утверждение":conflict?"ИНН/ФИО участника либо адресат перечисления противоречит данным договорной роли":
                    role.role().equals("PAID_FOR")?"Сопоставление ИНН участника с плательщиком; оплата за другое лицо сохраняет запрет SAFE":
                    material&&!direct&&!role.role().equals("CONTRACT_PARTY")?"Предметная роль не подтверждена соответствующей ролью contract_party; PAYER/RECIPIENT не означают автоматически агента, студента или заёмщика":
                    confirmed.isEmpty()?"Имя без однозначной принадлежности корректного ИНН и данных договора не подтверждает личность":"Личность связана с договорной стороной по ИНН и имени; предметная роль остаётся отдельным утверждением";
            out.add(finding("ROLE_CONFIRMATION",state,role.evidence(),reason,material?REQUIRED:INFORMATION,
                    "textRole",role.role(),"span",role.start()+":"+role.end(),"participantStart",role.participantStart(),"context",role.context(),"participant",role.participant(),"ownedInns",owned.stream().map(PaymentDetails.InnValue::normalized).toList(),"nameCandidates",possible,"identityConfirmed",confirmed,
                    "confirmedContractRoles",confirmedRoles,"financialRoleConfirmed",direct&&state==PASS,"payerRelation",relation,
                    "observedInnComparison",observedComparison,"clientIds",identifiedClients.stream().map(Party::clientId).toList(),"ambiguousClient",ambiguousClient,
                    "clientSearchComplete",lookupComplete,"bankRoleHint",role.bankRoleHint(),"thirdPartyConfirmed",thirdPartyConfirmed));
        }
        out.add(finding("THIRD_PARTY_CONTEXT",f.thirdParty()?UNKNOWN:NOT_APPLICABLE,"purpose",f.thirdParty()?
                "Текстовый риск оплаты за третье лицо; действующий запрет автоматической привязки сохранён":"Маркер не найден; отсутствие маркера не доказывает тождество плательщика и получателя услуги",INFORMATION,"assertion",f.thirdPartyAssertion()));
        return List.copyOf(out);
    }
}
