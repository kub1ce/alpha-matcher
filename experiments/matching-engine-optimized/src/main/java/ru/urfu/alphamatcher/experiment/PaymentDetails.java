package ru.urfu.alphamatcher.experiment;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Observations of the original text. None of these values establishes financial identity. */
public record PaymentDetails(List<Document> documents, List<Period> periods, List<Money> amounts,
                             List<Tax> taxes, List<Participant> participants, List<Role> roles,
                             List<InnValue> innValues, List<String> paymentKinds) {
    public enum State { VALID, INVALID, AMBIGUOUS, NOT_PERFORMED }
    public enum DocumentKind { CONTRACT, AGREEMENT, INVOICE, REPORT, REGISTRY, ACT, LETTER, DECLARATION, ORDER }
    public record DateValue(String surface, String value, State state) { }
    public record Document(DocumentKind kind, String type, String surface, String number,
                           String numberSurface, List<String> numberAlternatives, State numberState, DateValue date,
                           int start, int end) {
        public Document { numberAlternatives=List.copyOf(numberAlternatives); }
    }
    public record Period(String kind, String surface, String from, String to, State state) { }
    public record Money(String surface, BigDecimal value, String kind, State format, String currency) {
        public Money(String surface,BigDecimal value,String kind){this(surface,value,kind,State.VALID,"UNKNOWN");}
        public Money(String surface,BigDecimal value,String kind,State format){this(surface,value,kind,format,"UNKNOWN");}
    }
    public enum TaxMode { INCLUDED, ADDED, UNKNOWN }
    public record Tax(String surface, boolean exempt, BigDecimal rate, Money amount, TaxMode mode) {
        public Tax(String surface,boolean exempt,BigDecimal rate,Money amount) {this(surface,exempt,rate,amount,TaxMode.UNKNOWN);}
    }
    public record Participant(String kind, String surface, String key, List<String> canonicalHypotheses,
                              int start, int end) {
        public Participant { canonicalHypotheses=List.copyOf(canonicalHypotheses); }
    }
    public record Role(String role, String participant, String evidence, String certainty, MentionContexts.Context context, int start, int end, int participantStart, String bankRoleHint) {
        public Role(String role,String participant,String evidence,String certainty,MentionContexts.Context context,int start,int end,int participantStart) {
            this(role,participant,evidence,certainty,context,start,end,participantStart,null);
        }
        public Role(String role,String participant,String evidence,String certainty){this(role,participant,evidence,certainty,MentionContexts.Context.AFFIRMED,-1,-1,-1,null);}
    }
    public record InnValue(String surface, String normalized, State format, State checksum,
                           String participant, List<Integer> actualDigits, List<Integer> calculatedDigits, int participantStart) {
        public InnValue(String surface,String normalized,State format,State checksum,String participant,List<Integer> actual,List<Integer> calculated) {this(surface,normalized,format,checksum,participant,actual,calculated,-1);}
        public InnValue { actualDigits=List.copyOf(actualDigits);calculatedDigits=List.copyOf(calculatedDigits); }
    }
    public PaymentDetails {
        documents=List.copyOf(documents); periods=List.copyOf(periods); amounts=List.copyOf(amounts);
        taxes=List.copyOf(taxes); participants=List.copyOf(participants); roles=List.copyOf(roles);
        innValues=List.copyOf(innValues); paymentKinds=List.copyOf(paymentKinds);
    }
    public static PaymentDetails empty() { return new PaymentDetails(List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of()); }
    private static final String MONTH = "январ[ьяею]|феврал[ьяею]|март[аеу]?|апрел[ьяею]|ма[йяею]|июн[ьяею]|июл[ьяею]|август[аеу]?|сентябр[ьяею]|октябр[ьяею]|ноябр[ьяею]|декабр[ьяею]";
    private static final String NUMBER = "[\\p{L}\\p{N}][\\p{L}\\p{N}./_–—‑−-]{0,127}";
    private static final String CASH = "[+-]?(?:[0-9]{1,3}(?:[ \\u00a0\\u202f][0-9]{3})+|[0-9]+)(?:[.,-][0-9]{2})?";
    private static final Pattern DOC = pattern("(?iu)(?<!\\p{L})(договор(?:а|у|ом|е|ы|ов|ам|ами|ах)?|контракт(?:а|у|ом|е)?|дог\\.|агентск[а-яё]{2,4} +соглашени[а-яё]{1,3}|соглашени[а-яё]{1,3}|сч[её]т[а-яё]{0,3}(?:-фактур[а-яё]{0,3})?|отч[её]т[а-яё]{0,3}(?: +(?:комиссионера(?: +о +продажах)?|агента))?|реестр[а-яё]{0,3}|акт[а-яё]{0,3}|письм[а-яё]{1,3}|деклараци[а-яё]{1,3}|плат[её]жн[а-яё]{1,4} +поручени[а-яё]{1,3})(?!\\p{L})");
    private static final Pattern TYPE = pattern("(?iu) *"+ContractHeaders.TYPE+" *(?=[№#]|N\\.? +)");
    private static final Pattern MARK = pattern("(?iu) *[\"«]? *(?:[№#]|N\\.? +) *[\"«]? *("+NUMBER+")");
    private static final Pattern UNMARKED = pattern(" *("+NUMBER+")");
    private static final Pattern AT = pattern("(?iu)[\"»]? *от +");
    private static final Pattern DATE = pattern("[0-9]{1,2}\\.[0-9]{1,2}\\.[0-9]{2,4}(?![0-9])");
    private static final Pattern WORD_DATE = pattern("(?iu)(?:[а-яё-]+ +){1,12}(?:года|год)(?!\\p{L})");
    private static final Pattern TOTAL = pattern("(?iu)(?<!\\p{L})(?:сумма|на +сумму|сумму) *[:=]? *("+CASH+")(?![0-9])");
    private static final Pattern PAYMENT_TOTAL = pattern("(?iu)(?<!\\p{L})(?:общая +)?сумма +(?:платежа|перевода|банковской +операции) *[:=]? *("+CASH+")(?![0-9])");
    private static final Pattern EXEMPT = pattern("(?iu)(?<!\\p{L})(?:без +(?:НДС|налога *\\(НДС\\))|НДС +не +облагается)(?!\\p{L})");
    private static final Pattern VAT = pattern("(?iu)(?<!\\p{L})НДС *(?:\\(? *([+-]?[0-9]+(?:[.,][0-9]+)?) *% *\\)? *[,;:]? *)?("+CASH+")?");
    private static final Pattern MONTH_PERIOD = pattern("(?iu)(?<!\\p{L})за +("+MONTH+") +([0-9]{4})(?![0-9])");
    private static final Pattern RANGE = pattern("(?iu)(?<!\\p{L})за +(?:период +)?("+DATE.pattern()+")[–—-]("+DATE.pattern()+")");
    private static final Pattern DAY_PERIOD = pattern("(?iu)(?<!\\p{L})за +("+DATE.pattern()+")");
    private static final Pattern YEAR_PERIOD = pattern("(?iu)(?<!\\p{L})за +([0-9]{4}) +г(?:\\.|од[ау]?)?(?!\\p{L})");
    private static final Pattern QUARTER = pattern("(?iu)(?<!\\p{L})за +([1-4IVX]+) +квартал(?:а)? +([0-9]{4})(?![0-9])");
    private static final Pattern BASE = pattern("(?iu)(?<!\\p{L})(?:налоговая +база|база) *[:=]? *("+CASH+")(?![0-9])");
    private static final Pattern INN = pattern("(?iu)(?<!\\p{L})(?:ИНН(?:ы)?|INN)(?: +(?:плательщика|получателя|бенефициара|выгодоприобретателя))? *[:№#=-]? *([\\p{L}\\p{N}]+(?:[ .-][0-9]+)*)");
    private static final Pattern ROLE_GAP = pattern("(?iu)[-:=—– ]*(?:(?:ФИО|ИП|индивидуальный +предприниматель)[-:=—– ]*)?");
    private static final Pattern ROLE = pattern("(?iu)(?<!\\p{L})(турист(?:ка)?|обучающ[а-яё]+|адвокат[а-яё]*|агент(?:у|а|ом)?|принципал[а-яё]*|комиссионер[а-яё]*|комитент[а-яё]*|плательщик[а-яё]*|получател[а-яё]*|бенефициар[а-яё]*|выгодоприобретател[а-яё]*|за[её]мщик[а-яё]*|кредитор[а-яё]*|заимодав[а-яё]*|поручител[а-яё]*|гарант[а-яё]*|лизингополучател[а-яё]*|лизингодател[а-яё]*|арендатор[а-яё]*|арендодател[а-яё]*|представител[а-яё]*)(?!\\p{L})");
    private static final Pattern TAX_FORMULA = pattern("(?iu)(?:в *)?т\\. *ч\\. *(?:НДС|налог[а-яё]*)");
    static boolean taxFormula(CharSequence text, int from, int to) {
        return TAX_FORMULA.matcher(text.subSequence(from,to)).matches();
    }

    static PaymentDetails extract(String original, List<NameNormalizer.Mention> names, ParsingBudget budget) {
        String text=original==null?"":original;
        var documents=new ArrayList<Document>(); var periods=new ArrayList<Period>(); var amounts=new ArrayList<Money>();
        var taxes=new ArrayList<Tax>(); var participants=new ArrayList<Participant>(); var roles=new ArrayList<Role>();
        var inns=new ArrayList<InnValue>(); var kinds=new ArrayList<String>();
        var org=IdentityRules.ORGANIZATION.matcher(text);
        while(org.find()) {
            budget.match(); int end=IdentityRules.organizationEnd(text,org.end());
            String surface=text.substring(org.start(),end);
            participants.add(new Participant("ORGANIZATION",surface,NameNormalizer.organizationKey(surface),List.of(),org.start(),end));
        }
        for(var name:names) {
            budget.check(); String pattern=java.util.Arrays.stream(name.surface().split(" ")).map(Pattern::quote).collect(java.util.stream.Collectors.joining("[\\s\\p{Z}]+"));
            var match=Pattern.compile(pattern,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(text);
            if(match.find()) {
                String prefix=PurposeParser.normalize(text.substring(Math.max(0,match.start()-48),match.start()));
                String kind=prefix.matches("(?iu).*(?<!\\p{L})(?:ИП|индивидуальный предприниматель)$")?"ENTREPRENEUR":"PERSON";
                participants.add(new Participant(kind,match.group(),name.key(),name.canonicalHypotheses(),match.start(),match.end()));
            }
        }
        participants.sort(java.util.Comparator.comparingInt(Participant::start));
        var branch=pattern("(?iu)(?<!\\p{L})филиал(?:а|у|ом|е)? +[^,;.]{1,100}").matcher(text);
        while(branch.find()) {
            budget.match();String surface=branch.group().strip();
            String parent=participants.stream().filter(p->p.kind().equals("ORGANIZATION")&&p.end()<=branch.start()
                    && pattern("[, ]*").matcher(text.substring(p.end(),branch.start())).matches()).reduce((a,b)->b).map(Participant::surface).orElse(null);
            participants.add(new Participant("BRANCH",surface,NameNormalizer.key(surface),List.of(),branch.start(),branch.end()));
            roles.add(new Role("BRANCH_OF",parent,surface,"EXPLICIT_TEXT"));
        }
        var doc=DOC.matcher(text);
        while(doc.find()) {
            budget.match(); if(inside(participants,doc.start()))continue;
            String header=doc.group(); String lower=header.toLowerCase(Locale.ROOT); int offset=doc.end();
            var kind=lower.startsWith("договор")||lower.startsWith("контракт")||lower.equals("дог.")?DocumentKind.CONTRACT
                    :lower.contains("соглашени")?DocumentKind.AGREEMENT:lower.startsWith("сч")?DocumentKind.INVOICE
                    :lower.startsWith("отч")?DocumentKind.REPORT:lower.startsWith("реестр")?DocumentKind.REGISTRY
                    :lower.startsWith("акт")?DocumentKind.ACT:lower.startsWith("письм")?DocumentKind.LETTER
                    :lower.startsWith("деклараци")?DocumentKind.DECLARATION:DocumentKind.ORDER;
            var descriptor=TYPE.matcher(text).region(offset,text.length());
            if(kind==DocumentKind.CONTRACT && descriptor.lookingAt()) offset=descriptor.end();
            String typeSurface=text.substring(doc.start(),offset);
            String prefix=text.substring(Math.max(0,doc.start()-32),doc.start());
            var adjective=pattern("(?iu)(агентск[а-яё]+|кредитн[а-яё]+|комиссионн[а-яё]+|лизингов[а-яё]+) +$").matcher(prefix);
            if(adjective.find())typeSurface=adjective.group()+typeSurface;
            String number=null,numberSurface=null; List<String> alternatives=List.of();
            State numberState=State.NOT_PERFORMED;
            var marked=MARK.matcher(text).region(offset,text.length());
            if(marked.lookingAt()) {numberSurface=marked.group(1);offset=marked.end();numberState=State.VALID;}
            else {
                var unmarked=UNMARKED.matcher(text).region(offset,text.length());
                if(unmarked.lookingAt() && unmarked.group(1).matches(".*[0-9].*") && !DATE.matcher(unmarked.group(1)).matches()) {
                    numberSurface=unmarked.group(1);offset=unmarked.end();numberState=kind==DocumentKind.REPORT?State.AMBIGUOUS:State.VALID;
                }
            }
            if(numberSurface!=null) {
                number=numberSurface.endsWith(".")?numberSurface.substring(0,numberSurface.length()-1):numberSurface;
                alternatives=number.equals(numberSurface)?List.of(number):List.of(number,numberSurface);
            }
            DateValue date=null;var at=AT.matcher(text).region(offset,text.length());
            if(at.lookingAt()) {
                int start=at.end(); var numeric=DATE.matcher(text).region(start,text.length());
                var words=WORD_DATE.matcher(text).region(start,text.length());
                if(numeric.lookingAt()) {date=date(numeric.group());offset=numeric.end();}
                else if(words.lookingAt()) {date=date(words.group());offset=words.end();}
                else {var incomplete=pattern("[^,;]{1,80}").matcher(text).region(start,text.length());
                    if(incomplete.lookingAt()) {date=new DateValue(incomplete.group(),null,State.AMBIGUOUS);offset=incomplete.end();}
                    else date=new DateValue("",null,State.AMBIGUOUS);}

            }
            if(alternatives.size()>1)numberState=State.AMBIGUOUS;
            documents.add(new Document(kind,contractType(typeSurface),text.substring(doc.start(),offset),number,numberSurface,alternatives,numberState,date,doc.start(),offset));
        }
        var paymentTotal=PAYMENT_TOTAL.matcher(text);while(paymentTotal.find()){budget.match();if(!inside(participants,paymentTotal.start()))amounts.add(observedMoney(text,paymentTotal.start(1),paymentTotal.end(1),"PAYMENT_TOTAL"));}
        var total=TOTAL.matcher(text);while(total.find()) {budget.match();if(!inside(participants,total.start()))amounts.add(observedMoney(text,total.start(1),total.end(1),"TOTAL_TEXT"));}
        var base=BASE.matcher(text);while(base.find()){budget.match();if(!inside(participants,base.start()))amounts.add(observedMoney(text,base.start(1),base.end(1),"TAX_BASE"));}
        var exempt=EXEMPT.matcher(text);var exemptRanges=new ArrayList<int[]>();
        while(exempt.find()) {budget.match();if(inside(participants,exempt.start()))continue;taxes.add(new Tax(exempt.group(),true,null,null));exemptRanges.add(new int[]{exempt.start(),exempt.end()});}
        var vat=VAT.matcher(text);while(vat.find()) {
            budget.match();if(inside(participants,vat.start())||exemptRanges.stream().anyMatch(r->vat.start()>=r[0]&&vat.start()<r[1]))continue;
            String before=PurposeParser.normalize(text.substring(Math.max(0,vat.start()-60),vat.start()));
            TaxMode mode=before.matches("(?iu).*(?:в т\\. *ч\\.|в том числе|включая)$")?TaxMode.INCLUDED
                    :before.matches("(?iu).*(?:плюс|сверх(?: базы)?|дополнительно)$")?TaxMode.ADDED:TaxMode.UNKNOWN;
            taxes.add(new Tax(vat.group(),false,vat.group(1)==null?null:new BigDecimal(vat.group(1).replace(',','.')),vat.group(2)==null?null:observedMoney(text,vat.start(2),vat.end(2),"VAT"),mode));
        }
        var range=RANGE.matcher(text);var ranges=new ArrayList<int[]>();
        while(range.find()) {budget.match();var a=date(range.group(1));var b=date(range.group(2));periods.add(new Period("RANGE",range.group(),a.value(),b.value(),a.state()==State.VALID&&b.state()==State.VALID?(a.value().compareTo(b.value())<=0?State.VALID:State.INVALID):State.AMBIGUOUS));ranges.add(new int[]{range.start(),range.end()});}
        var day=DAY_PERIOD.matcher(text);while(day.find()) {budget.match();if(ranges.stream().anyMatch(r->day.start()>=r[0]&&day.start()<r[1]))continue;var d=date(day.group(1));periods.add(new Period("DAY",day.group(),d.value(),d.value(),d.state()));}
        var month=MONTH_PERIOD.matcher(text);while(month.find()) {budget.match();int m=month(month.group(1));try {String value=YearMonth.of(Integer.parseInt(month.group(2)),m).toString();periods.add(new Period("MONTH",month.group(),value,value,State.VALID));} catch(DateTimeException e){periods.add(new Period("MONTH",month.group(),null,null,State.INVALID));}}
        var year=YEAR_PERIOD.matcher(text);while(year.find()) {budget.match();periods.add(new Period("YEAR",year.group(),year.group(1),year.group(1),State.VALID));}
        var quarter=QUARTER.matcher(text);while(quarter.find()) {budget.match();
            int n=switch(quarter.group(1).toUpperCase(Locale.ROOT)){case "I","1"->1;case "II","2"->2;case "III","3"->3;case "IV","4"->4;default->0;};
            if(n==0)periods.add(new Period("QUARTER",quarter.group(),null,null,State.INVALID));
            else {var start=LocalDate.of(Integer.parseInt(quarter.group(2)),(n-1)*3+1,1);periods.add(new Period("QUARTER",quarter.group(),start.toString(),start.plusMonths(3).minusDays(1).toString(),State.VALID));}}
        var role=ROLE.matcher(text);while(role.find()) {
            budget.match();if(inside(participants,role.start()))continue;String value=role.group().toLowerCase(Locale.ROOT);
            String type=value.startsWith("турист")?"TOURIST":value.startsWith("обучающ")?"STUDENT":value.startsWith("адвокат")?"LAWYER":value.startsWith("принципал")?"PRINCIPAL":value.startsWith("комиссионер")?"COMMISSIONER":value.startsWith("комитент")?"COMMITTENT":value.startsWith("плательщик")?"PAYER":value.startsWith("получател")?"RECIPIENT":value.startsWith("бенефициар")||value.startsWith("выгодоприобретател")?"BENEFICIARY":value.startsWith("заёмщик")||value.startsWith("заемщик")?"BORROWER":value.startsWith("кредитор")||value.startsWith("заимодав")?"LENDER":value.startsWith("поручител")?"SURETY":value.startsWith("гарант")?"GUARANTOR":value.startsWith("лизингополучател")?"LESSEE":value.startsWith("лизингодател")?"LESSOR":value.startsWith("арендатор")?"TENANT":value.startsWith("арендодател")?"LANDLORD":value.startsWith("представител")?"REPRESENTATIVE":"AGENT";
            Participant bound=participants.stream().filter(p->p.start()>=role.end()&&ROLE_GAP.matcher(text).region(role.end(),p.start()).matches()).findFirst().orElse(null);
            String transferPrefix=normalizedPrefix(text,role.start(),100);
            String bankHint=transferRecipient(type,transferPrefix)?"RECIPIENT":null;
            roles.add(new Role(type,bound==null?null:bound.surface(),role.group(),"EXPLICIT_TEXT",MentionContexts.roleContext(text,role.start(),role.end()),role.start(),role.end(),bound==null?-1:bound.start(),bankHint));
        }
        for(var p:participants) {
            String before=normalizedPrefix(text,p.start(),100)+" ";
            if(before.matches("(?isu).*за +(?:обучение|организацию +образовательного +процесса +за) +$"))roles.add(contextRole("STUDENT",p,before.strip(),"CONTEXTUAL",text));
            if(before.matches("(?isu).*за +(?:(?:третье +лицо|третьего +лица|ИП) +)?$"))roles.add(contextRole("PAID_FOR",p,before.strip(),"TEXTUAL_RISK",text));
            if(before.matches("(?isu).*для +$"))roles.add(contextRole("SERVICE_FOR",p,before.strip(),"CONTEXTUAL",text));
            if(p.kind().equals("ENTREPRENEUR") && before.matches("(?isu).*с +ИП +$"))roles.add(contextRole("CONTRACT_PARTY",p,before.strip(),"CONTEXTUAL",text));
        }
        var inn=INN.matcher(text);while(inn.find()) {
            budget.match();if(inside(participants,inn.start()))continue;
            String raw=inn.group(1),value=raw.replaceAll("[\\s\\p{Z}.-]","");
            var validation=Inn.inspect(value);
            boolean format=validation.formatValid();
            var actual=validation.actualDigits();var calculated=validation.calculatedDigits();
            Participant owner=participants.stream().filter(p->p.end()<=inn.start()&&inn.start()-p.end()<128
                    && pattern("[, ]*").matcher(text.substring(p.end(),inn.start())).matches())
                    .reduce((a,b)->b).orElse(null);
            inns.add(new InnValue(raw,value,format?State.VALID:State.INVALID,format?(validation.valid()?State.VALID:State.INVALID):State.NOT_PERFORMED,owner==null?null:owner.surface(),List.copyOf(actual),List.copyOf(calculated),owner==null?-1:owner.start()));
        }
        String lower=text.toLowerCase(Locale.ROOT);
        if(pattern("(?iu)(?<!\\p{L})ЕНП(?!\\p{L})").matcher(text).find())kinds.add("UNIFIED_TAX_PAYMENT");
        if(lower.contains("обеспечительн")&&lower.contains("депозит"))kinds.add("SECURITY_DEPOSIT");
        if(lower.contains("лизингов")&&lower.contains("платеж"))kinds.add("LEASE_PAYMENT");
        if(lower.contains("зарплатному проекту"))kinds.add("PAYROLL_PROJECT");
        if(pattern("(?iu)перечислен[а-яё]+ +(?:денежных +)?средств +агенту").matcher(text).find())kinds.add("AGENT_TRANSFER");
        if(pattern("(?iu)перечислен[а-яё]+ +выручки +принципалу").matcher(text).find())kinds.add("PRINCIPAL_REVENUE_TRANSFER");
        return new PaymentDetails(documents,periods,amounts,taxes,participants,roles,inns,kinds);
    }
    private static String normalizedPrefix(String text,int end,int limit) {
        String value=PurposeParser.normalize(text.substring(0,end));
        return value.substring(Math.max(0,value.length()-limit));
    }
    private static Role contextRole(String type,Participant p,String evidence,String certainty,String text) {
        String expression=switch(type) {
            case "SERVICE_FOR" -> "для +";
            case "CONTRACT_PARTY" -> "с +ИП +";
            case "STUDENT" -> "за +(?:обучение|организацию +образовательного +процесса +за) +";
            default -> "за +(?:(?:третье +лицо|третьего +лица|ИП) +)?";
        };
        int anchor=p.start();
        var marker=pattern("(?iu)(?<!\\p{L})"+expression+"$").matcher(text).region(0,p.start());
        if(marker.find())anchor=marker.start();
        return new Role(type,p.surface(),evidence,certainty,MentionContexts.roleContext(text,anchor,p.start()),anchor,p.start(),p.start(),null);
    }
    private static boolean transferRecipient(String type,String prefix) {
        return (type.equals("AGENT")||type.equals("PRINCIPAL")) && prefix.matches("(?iu).*(?<!\\p{L})перечислен[а-яё]+(?: +(?:денежных +)?средств| +выручки)?$");
    }
    private static Pattern pattern(String regex) { return Pattern.compile(regex.replace(" ", "[\\s\\p{Z}]")); }
    private static boolean inside(List<Participant> participants,int offset) {return participants.stream().anyMatch(p->p.kind().equals("ORGANIZATION")&&offset>p.start()&&offset<p.end());}
    private static Money observedMoney(String text,int start,int end,String kind) {
        int following=end;while(following<text.length()&&(Character.isWhitespace(text.charAt(following))||Character.isSpaceChar(text.charAt(following))))following++;
        boolean continuation=following<text.length()&&Character.isDigit(text.charAt(following))
                ||end+1<text.length()&&".,-".indexOf(text.charAt(end))>=0&&Character.isDigit(text.charAt(end+1));
        if(continuation) {
            int stop=end;while(stop<text.length()&&stop-start<128&&(Character.isDigit(text.charAt(stop))||Character.isSpaceChar(text.charAt(stop))||".,-".indexOf(text.charAt(stop))>=0))stop++;
            return new Money(text.substring(start,stop).strip(),null,kind,State.INVALID);
        }
        Money result=money(text.substring(start,end),kind);
        var currency=pattern("(?iu)^[ ]*(руб(?:лей|ля|ль|\\.)?|RUB|₽|USD|EUR|CNY|GBP|BYN|KZT|доллар[а-яё]*|евро|юан[а-яё]*|тенге)(?!\\p{L})").matcher(text.substring(end,Math.min(text.length(),end+40)));
        String code="UNKNOWN";
        if(currency.find()) {String token=currency.group(1).toUpperCase(Locale.ROOT);code=token.startsWith("РУБ")||token.equals("₽")?"RUB":token.startsWith("ДОЛЛАР")?"USD":token.equals("ЕВРО")?"EUR":token.startsWith("ЮАН")?"CNY":token.equals("ТЕНГЕ")?"KZT":token;}
        return new Money(result.surface(),result.value(),kind,result.format(),code);
    }
    private static Money money(String surface,String kind) {return new Money(surface,new BigDecimal(surface.replaceAll("[\\s\\p{Z}]", "").replace(',','.').replaceFirst("(?<=\\d)-(?=\\d{2}$)",".")),kind);}
    private static String contractType(String value) {
        String s=value.toLowerCase(Locale.ROOT);
        for(var entry:List.of(Map.entry("агентск","AGENCY"),Map.entry("комисси","COMMISSION"),Map.entry("лизинг","LEASING"),Map.entry("аренд","RENTAL"),Map.entry("кредит","CREDIT"),Map.entry("займ","LOAN"),Map.entry("обучени","EDUCATION"),Map.entry("постав","SUPPLY"),Map.entry("услуг","SERVICES")))if(s.contains(entry.getKey()))return entry.getValue();
        return "UNSPECIFIED";
    }
    private static int month(String value) {
        String s=value.toLowerCase(Locale.ROOT);String[] stems={"январ","феврал","март","апрел","ма","июн","июл","август","сентябр","октябр","ноябр","декабр"};
        for(int i=0;i<stems.length;i++)if(s.startsWith(stems[i]))return i+1;return 0;
    }
    static DateValue date(String surface) {
        if(DATE.matcher(surface).matches()) {
            String[] p=surface.split("\\.");if(p[2].length()==2)return new DateValue(surface,null,State.AMBIGUOUS);
            try {return new DateValue(surface,LocalDate.of(Integer.parseInt(p[2]),Integer.parseInt(p[1]),Integer.parseInt(p[0])).toString(),State.VALID);}catch(DateTimeException e){return new DateValue(surface,null,State.INVALID);}
        }
        var m=pattern("(?iu)^(.+?) +("+MONTH+") +(.+?) +год[а]?$").matcher(PurposeParser.normalize(surface));
        if(m.matches()) {
            int day=ordinal(m.group(1)),year=wordYear(m.group(3));
            if(day>0&&year>0)try{return new DateValue(surface,LocalDate.of(year,month(m.group(2)),day).toString(),State.VALID);}catch(DateTimeException e){return new DateValue(surface,null,State.INVALID);}
        }
        return new DateValue(surface,null,State.AMBIGUOUS);
    }
    private static int wordYear(String value) {
        String s=value.toLowerCase(Locale.ROOT);if(s.matches("[0-9]{4}"))return Integer.parseInt(s);
        if(s.equals("двухтысячного"))return 2000;
        if(s.startsWith("две тысячи ")) {int n=ordinal(s.substring(11));return n>0?2000+n:0;}return 0;
    }
    private static int ordinal(String value) {
        String s=value.toLowerCase(Locale.ROOT);String[] units={"первого","второго","третьего","четвертого","пятого","шестого","седьмого","восьмого","девятого","десятого","одиннадцатого","двенадцатого","тринадцатого","четырнадцатого","пятнадцатого","шестнадцатого","семнадцатого","восемнадцатого","девятнадцатого"};
        for(int i=0;i<units.length;i++)if(s.replace('ё','е').equals(units[i]))return i+1;
        String[] tens={"двадцать","тридцать","сорок","пятьдесят","шестьдесят","семьдесят","восемьдесят","девяносто"};
        String[] ord={"двадцатого","тридцатого","сорокового","пятидесятого","шестидесятого","семидесятого","восьмидесятого","девяностого"};
        for(int i=0;i<tens.length;i++){if(s.equals(ord[i]))return (i+2)*10;if(s.startsWith(tens[i]+" ")){int n=ordinal(s.substring(tens[i].length()+1));return n>0&&n<10?(i+2)*10+n:0;}}return 0;
    }
}
