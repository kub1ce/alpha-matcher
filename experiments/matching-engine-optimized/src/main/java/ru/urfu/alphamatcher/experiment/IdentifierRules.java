package ru.urfu.alphamatcher.experiment;

import java.util.regex.Pattern;

final class IdentifierRules {
    private static final Pattern INN=Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:ИНН(?:ы)?|INN)(?: +(?:плательщика|получателя|выгодоприобретателя|бенефициара))? *[:№#=-]? *");
    private static final Pattern INN_SUFFIX=Pattern.compile("(?iu)ИНН(?:ы)? +(плательщика|получателя|выгодоприобретателя|бенефициара)");
    private static final Pattern DIGITS=Pattern.compile("[0-9][0-9 .-]{0,32}");
    private static final Pattern CONTRACT=Pattern.compile("(?iu)(?<!\\p{L})(?:договор(?:а|у|ом|е|ы|ов|ам|ами|ах)?|контракт(?:а|у|ом|е|ы|ов|ам|ами|ах)?|дог\\.?|д-р(?:а|у)?|дг\\.?|contract)(?!\\p{L}) *(?:(?:один|единственный) *: *(?=[№#]))?(?:"+ContractHeaders.TYPE+" +(?=[№#]|N +))?(?:[:№#] *|N(?= +) *)*");
    private static final Pattern ITEM_MARKER=Pattern.compile("(?iu)(?:[№#]|N(?= +)) *");
    private static final Pattern NUMBER_LABEL=Pattern.compile("(?iu)(?:под +номером|с +номером|номер|number|no\\.?)(?!\\p{L}) *[:№#=-]? *");
    private static final Pattern UNCERTAIN_COORDINATOR=Pattern.compile("(?iu) +(?:or|или|либо)(?!\\p{L})");
    private static final Pattern NUMBER_NEXT_FIELD=Pattern.compile("(?iu)(?:ИНН|INN|ФИО|плательщик|получатель|beneficiary|payer|recipient|договор|contract|без НДС)(?!\\p{L})");
    private static final Pattern PAREN_FIELD=Pattern.compile("(?iu)(?:\\(|\\[) *(?:ИНН|INN|ФИО|ООО|ПАО|АО|ИП)(?!\\p{L})");
    private static final Pattern NUMBER=Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}./_-]{0,127}");
    private static final Pattern SEPARATOR=Pattern.compile("(?iu) *(?:[,;，；]+|/|(?:и|and)(?!\\p{L})) *");
    private static final Pattern FUNCTION_WORD=Pattern.compile("(?iu)(?:не|ни|для|и|в|по|от|без|или|либо|к|с|из|о|об|а|но)");
    private static final Pattern FRAMEWORK_PREFIX=Pattern.compile("рамочн(?:ому|ого|ым|ый|ом) +$");
    private static final Pattern ALPHABETIC=Pattern.compile("\\p{L}+(?:[/._-]\\p{L}+)*");
    private static final Pattern PLURAL=Pattern.compile("(?iu)договор(?:ы|ов|ам|ами|ах)(?!\\p{L})");
    private static final java.util.Set<String> NEXT_FIELD=java.util.Set.of("ИНН","INN","ФИО","ООО","ПАО","АО","ИП","БЕЗ","ПЕРИОД","ОСНОВАНИЕ","ПЛАТЁЖ","ПЛАТЕЖ","ПЛАТЕЛЬЩИК","ПОЛУЧАТЕЛЬ","БЕНЕФИЦИАР","ОТ","НА","ПО","ЗА","СУММА");
    private static final java.util.Set<String> PROSE=java.util.Set.of("СТОРОНЫ","УЧАСТНИКИ","ОДИН","ЕДИНСТВЕННЫЙ","ПРОЦЕНТНОГО","ПОРУЧИТЕЛЬСТВА","ЗАЛОГА","ПОСТАВКИ","АРЕНДЫ","ЗАЙМА","УСЛУГ","ОКАЗАНИЯ","СТРАХОВАНИЯ","ОБСЛУЖИВАНИЯ","КУПЛИ-ПРОДАЖИ","ОТСУТСТВУЕТ","НЕИЗВЕСТЕН");
    enum Interpretation { IDENTIFIER, CONTRACT_TYPE_OR_TITLE }
    record UnmarkedReference(String surface,int start,int end,java.util.List<Interpretation> interpretations) {
        String diagnostic() {
            return "UNSUPPORTED_CONTRACT: ambiguous unmarked reference '"+surface+"' at ["+start+","+end+")"
                    +"; interpretations="+interpretations+"; explicit number label or quoted value required; a DB hit/INN is not intent proof";
        }
    }
    private static final Pattern REFERENCE_DATE=Pattern.compile("(?iu) +от +([0-9]{2}\\.[0-9]{2}\\.[0-9]{4})(?=$|[ .,;\"])");
    // Separate alphabetic sections (e.g. SC-101/А) remain literal certified keys.
    // Flag script transitions inside a section, including Cyrillic lookalikes amid digits.
    private static final Pattern MIXED_SECTION=Pattern.compile("[A-Za-z][А-Яа-яЁё]|[А-Яа-яЁё][A-Za-z]|[0-9][АВЕКМНОРСТХавекмнорстху]|[АВЕКМНОРСТХавекмнорстху][0-9]");
    private static final Pattern REFERENCE_AMOUNT=Pattern.compile("(?iu) +на +[0-9]{1,12}(?: [0-9]{3})*(?:[.,][0-9]{1,2})? +(?:руб(?:лей|ля|ль)?\\.?|RUB|₽)(?=$|[ ,;])");
    private static final Pattern INN_DISCUSSION=Pattern.compile("(?iu)(?:ошибочен|ошибочный|указан +ошибочно)(?=$|[ .;,])");
    private static final Pattern NEGATIVE_DISCUSSION=Pattern.compile("(?iu)(?:стороны|участники) +не +(?:заключали|заключили|подписывали)(?=$|[ .;,])");
    private IdentifierRules() { }
    static void extract(CharSequence text,PurposeParser.Evidence out,ParsingBudget budget) {
        var inns=INN.matcher(text);
        while(inns.find()) {
            budget.match(); if(IdentityRules.insideQuotedOrganizationName(text,inns.start(),budget,out))continue; String role=ContextRules.role(text,inns.start());
            String prefixRole=role;
            var suffix=INN_SUFFIX.matcher(inns.group()); if(suffix.find()) role=ContextRules.suffixRole(suffix.group(1));
            boolean roleConflict=!prefixRole.equals("UNKNOWN") && !role.equals("UNKNOWN") && !prefixRole.equals(role);
            if(roleConflict) out.issues.add("CONFLICTING_ROLE_CLAIMS: роли до и после метки ИНН противоречат друг другу");
            int offset=inns.end(); if(INN_DISCUSSION.matcher(text).region(offset,text.length()).lookingAt())continue; boolean first=true;
            while(offset<text.length()) {
                var token=DIGITS.matcher(text).region(offset,text.length());
                if(!token.lookingAt()) { if(first) out.issues.add("INVALID_INN_FORMAT: после метки нет ИНН"); break; }
                budget.match(); first=false; String value=token.group().replaceAll("[^0-9]", "");
                (Inn.valid(value)?out.inns:out.invalid).add(value);
                if(!role.equals("UNKNOWN")) out.claims.add(new PurposeParser.RoleClaim("INN",value,role));
                if(roleConflict) out.claims.add(new PurposeParser.RoleClaim("INN",value,prefixRole));
                if(token.end()<text.length() && Character.isLetterOrDigit(text.charAt(token.end())) && !Character.isWhitespace(text.charAt(token.end()-1))) out.issues.add("INVALID_INN_FORMAT: недопустимое продолжение ИНН");
                if(token.end()<text.length() && !Character.isWhitespace(text.charAt(token.end()-1)) && ",;/)]\"".indexOf(text.charAt(token.end()))<0 && !Character.isLetterOrDigit(text.charAt(token.end()))) out.issues.add("INVALID_INN_FORMAT: неподдерживаемый разделитель внутри реквизита");
                var separator=SEPARATOR.matcher(text).region(token.end(),text.length()); if(!separator.lookingAt()) break;
                offset=separator.end();
                if(offset>=text.length() || !Character.isDigit(text.charAt(offset))) {
                    if(separator.group().contains("/") && offset<text.length() && !Pattern.matches("(?iu)^(?:ИНН|договор|ФИО).*",text.subSequence(offset,text.length()))) out.issues.add("INVALID_INN_FORMAT: неподтверждённое продолжение списка");
                    break;
                }
            }
            if(first) out.issues.add("INVALID_INN_FORMAT: пустое значение");
        }
        var contracts=CONTRACT.matcher(text);
        while(contracts.find()) {
            budget.match();
            if(IdentityRules.insideOrganizationName(text,contracts.start(),budget,out))continue;
            boolean quotedStatement=text.subSequence(0,contracts.start()).chars().filter(c->c=='"').count()%2==1;
            if(quotedStatement)
                out.issues.add("UNRESOLVED_MENTION_CONTEXT: contract in a quoted statement at normalized ["+contracts.start()+","+contracts.end()+")");
            if(!ITEM_MARKER.matcher(contracts.group()).find() && NEGATIVE_DISCUSSION.matcher(text).region(contracts.end(),text.length()).lookingAt())continue;
            String prefix=WindowedText.slice(text,Math.max(0,contracts.start()-80),contracts.start()).toLowerCase(java.util.Locale.ROOT);
            if(out.frameworkReferenceSeen && prefix.contains("основание платежа") && prefix.endsWith("рамочный ")
                    && contracts.end()<text.length() && ",.;".indexOf(text.charAt(contracts.end()))>=0)continue;
            int offset=contracts.end(); boolean first=true;int referencesBefore=out.references.size();
            boolean explicitlyNumbered=ITEM_MARKER.matcher(contracts.group()).find();
            boolean lexicalNumber=false;
            // A lexical number label is a structural observation, not an inference from a DB hit.
            if(!explicitlyNumbered){
                var label=NUMBER_LABEL.matcher(text).region(offset,text.length());
                if(label.lookingAt()){offset=label.end();explicitlyNumbered=true;lexicalNumber=true;}
            }
            boolean explicitList=PLURAL.matcher(contracts.group()).find(),alphabeticSeen=false, uncertain=false;
            boolean statementSeparator=false;
            while(offset<text.length()) {
                var marker=ITEM_MARKER.matcher(text).region(offset,text.length());
                if(marker.lookingAt()) offset=marker.end();
                if(offset>=text.length()) { out.issues.add("UNSUPPORTED_CONTRACT: пустой элемент списка"); break; }
                if(!first && !marker.lookingAt() && CONTRACT.matcher(text).region(offset,text.length()).lookingAt()) break;
                if(!first && !marker.lookingAt() && PAREN_FIELD.matcher(text).region(offset,text.length()).lookingAt()) break;
                if(!first && !marker.lookingAt() && MentionContexts.documentAt(text, offset)) break;
                char wrapper=0;
                if(text.charAt(offset)=='(' || text.charAt(offset)=='['){wrapper=text.charAt(offset++);while(offset<text.length()&&text.charAt(offset)==' ')offset++;}
                if(offset==text.length()){out.issues.add("UNSUPPORTED_CONTRACT: пустая группа номера");break;}
                boolean quoted=text.charAt(offset)=='"';
                if(quoted) offset++;
                while(offset<text.length() && text.charAt(offset)==' ') offset++;
                var token=NUMBER.matcher(text).region(offset,text.length());
                if(!token.lookingAt()) {
                    // A parenthesized next field is parsed independently, not a malformed second number.
                    if(!first && !marker.lookingAt() && !quoted && PAREN_FIELD.matcher(text).region(offset,text.length()).lookingAt()) break;
                    out.issues.add("UNSUPPORTED_CONTRACT: неподдерживаемый элемент списка номеров"); break;
                }
                String number=token.group();
                String validationNumber=number.endsWith(".")?ContractBoundaries.syntaxCore(number):number;
                if(!asciiDigit(number)) {
                    String upper=number.toUpperCase(java.util.Locale.ROOT);
                    if (statementSeparator && !marker.lookingAt() && !quoted && !explicitList) {
                        if (!inheritedStatementItem(text, token.end(), validationNumber, explicitlyNumbered))
                            break;
                    }
                    if (!quoted && FUNCTION_WORD.matcher(validationNumber).matches()) {
                        if (first || marker.lookingAt())
                            out.issues.add("UNSUPPORTED_CONTRACT: unquoted function word in number field");
                        break;
                    }
                    if(lexicalNumber && !quoted && !number.equals(upper)){
                        out.issues.add("UNSUPPORTED_CONTRACT: lexical number field has an unquoted prose-like value");break;
                    }
                    if(!first && NEXT_FIELD.contains(upper) && !marker.lookingAt() && !quoted) break;
                    boolean strongMarker=first&&explicitlyNumbered||marker.lookingAt()||quoted;
                    boolean inheritedMarker=explicitlyNumbered&&number.equals(upper);
                    if(!alphabetic(validationNumber,strongMarker||inheritedMarker)) {
                        if(strongMarker && PROSE.contains(upper)){out.issues.add("UNSUPPORTED_CONTRACT: grammatical/type word in explicit number field at normalized ["+token.start()+","+token.end()+"): "+number);break;}
                        // An unmarked word is not an identifier. An ambiguous second item must block SAFE.
                        boolean identifierLike=number.equals(upper)||number.indexOf('/')>=0||number.indexOf('-')>=0||number.indexOf('.')>=0||number.indexOf('_')>=0;
                        if(first || strongMarker || inheritedMarker || explicitList || alphabeticSeen || identifierLike) out.issues.add(new UnmarkedReference(number,token.start(),token.end(),java.util.List.of(Interpretation.IDENTIFIER,Interpretation.CONTRACT_TYPE_OR_TITLE)).diagnostic());
                        break;
                    }
                    alphabeticSeen=true;
                }
                budget.match(); first=false;
                if(quoted && (token.end()==text.length() || text.charAt(token.end())!='"')) out.issues.add("UNSUPPORTED_CONTRACT: незакрытые кавычки номера");
                else if(!ContractBoundaries.supportedTail(text,token.end(),quoted,number)) out.issues.add("UNSUPPORTED_CONTRACT: номер длиннее 128 символов или неподтверждённая граница");
                else {
                    String observed=PurposeParser.number(number);
                    out.numbers.add(observed);
                    boolean latin=number.codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.LATIN);
                    boolean cyrillic=number.codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.CYRILLIC);
                    if(latin && cyrillic && MIXED_SECTION.matcher(number).find())out.issues.add("MIXED_SCRIPT_CONTRACT: mixed Cyrillic/Latin section retained without confusable folding");
                    var reference=ContractBoundaries.reference(text,token.start(),token.end(),quoted);
                    out.references.add(reference);
                    if(FRAMEWORK_PREFIX.matcher(prefix).find())out.frameworkReferenceSeen=true;
                    if(reference.completeness()!=PurposeParser.Completeness.COMPLETE)out.issues.add("MATCH_LIMIT: incomplete bounded contract interpretations");
                    int next=token.end();
                    while(next<text.length()&&text.charAt(next)==' ')next++;
                    if(lexicalNumber && !quoted && next>token.end() && next<text.length()
                            && Character.isLetterOrDigit(text.charAt(next))
                            && !NUMBER_NEXT_FIELD.matcher(text).region(next,text.length()).lookingAt()
                            && !SEPARATOR.matcher(text).region(token.end(),text.length()).lookingAt())
                        out.issues.add("UNSUPPORTED_CONTRACT: unprocessed lexical number-field continuation");
                }
                int quotedEnd=token.end()+(quoted?1:0);
                if(wrapper!=0 && (quotedEnd>=text.length() || text.charAt(quotedEnd)!=(wrapper=='('?')':']')))
                    out.issues.add("UNSUPPORTED_CONTRACT: незакрытая группа номера");
                int end=ContractBoundaries.afterQuotedOrGrouped(text,token.end(),quoted,wrapper);
                var date=REFERENCE_DATE.matcher(text).region(end,text.length());
                if(date.lookingAt()) {
                    try { java.time.LocalDate.parse(date.group(1),java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT)); end=date.end(); }
                    catch(java.time.DateTimeException invalid) { out.issues.add("UNSUPPORTED_CONTRACT: invalid reference date"); break; }
                }
                var amount=REFERENCE_AMOUNT.matcher(text).region(end,text.length());if(amount.lookingAt())end=amount.end();else if(date.lookingAt() && end+4<=text.length() && text.subSequence(end,end+4).toString().equals(" на ")){out.issues.add("UNSUPPORTED_CONTRACT: unclassified amount/list continuation");break;}
                MentionContexts.inspectContractSuffix(text,end,out,budget);
                if (!out.references.isEmpty()) {
                    int last=out.references.size()-1;
                    var ref=out.references.get(last);
                    if (ref.start()==token.start()) {
                        var context=MentionContexts.contractContext(text,contracts.start(),ref.end(),end,quotedStatement);
                        out.references.set(last,ref.withContext(context));
                        if (context!=MentionContexts.Context.AFFIRMED)
                            out.issues.add("UNRESOLVED_MENTION_CONTEXT: "+context+" contract at normalized ["+ref.start()+","+ref.end()+")");
                        if (explicitList && last>referencesBefore) {
                            var group=MentionContexts.groupSuffix(text,ref.end());
                            if (group!=MentionContexts.Context.ABSENT)
                                for(int i=referencesBefore;i<=last;i++) {
                                    var item=out.references.get(i);
                                    if(item.context()==MentionContexts.Context.AFFIRMED)
                                        out.references.set(i,item.withContext(group));
                                }
                        }
                    }
                }
                var alternative=UNCERTAIN_COORDINATOR.matcher(text).region(end,text.length());
                if(alternative.lookingAt()){
                    out.issues.add("UNSUPPORTED_CONTRACT: unresolved alternative-reference coordination");
                    uncertain=true; statementSeparator=false; offset=alternative.end();
                    while(offset<text.length() && ContractBoundaries.space(text.charAt(offset)))offset++;
                    if(CONTRACT.matcher(text).region(offset,text.length()).lookingAt()) break;
                    continue;
                }
                var separator=SEPARATOR.matcher(text).region(end,text.length());
                if(!separator.lookingAt()) {
                    if(end<text.length() && text.charAt(end)==' ') {
                        if(ITEM_MARKER.matcher(text).region(end+1,text.length()).lookingAt())
                            out.issues.add("UNSUPPORTED_CONTRACT: adjacent explicit number marker without a list boundary");
                        var adjacent=NUMBER.matcher(text).region(end+1,text.length());
                        if(adjacent.lookingAt() && (alphabetic(adjacent.group(),false)||asciiDigit(adjacent.group())
                                || explicitList && adjacent.group().equals(adjacent.group().toUpperCase(java.util.Locale.ROOT))
                                    && !NEXT_FIELD.contains(adjacent.group()) && alphabetic(adjacent.group(),true)))
                            out.issues.add("UNSUPPORTED_CONTRACT: между возможными номерами нет разделителя");
                    }
                    break;
                }
                offset=separator.end();
                statementSeparator=separator.group().indexOf(';')>=0 || separator.group().indexOf('；')>=0;
                if(offset==text.length())break; // terminal field punctuation, not a discarded second reference
            }
            if (uncertain) for(int i=referencesBefore;i<out.references.size();i++) {
                var ref=out.references.get(i);
                if (ref.context()==MentionContexts.Context.AFFIRMED)
                    out.references.set(i,ref.withContext(MentionContexts.Context.UNKNOWN));
            }
            if(explicitList && out.references.size()==referencesBefore+1){
                var only=out.references.get(referencesBefore);
                if(!only.quoted() && only.surface().contains("/"))out.issues.add("UNSUPPORTED_CONTRACT: compact plural slash notation has unresolved scalar/list interpretations");
            }
            if(first) out.issues.add("UNSUPPORTED_CONTRACT: нет подтверждённого номера");
        }
    }
    static boolean asciiDigit(String token) {
        for(int i=0;i<token.length();i++) {
            char ch=token.charAt(i);
            if(ch>='0' && ch<='9') return true;
        }
        return false;
    }
    private static boolean inheritedStatementItem(CharSequence text, int end, String value, boolean numbered) {
        if (NEXT_FIELD.contains(value.toUpperCase(java.util.Locale.ROOT))) return false;
        while (end < text.length() && ContractBoundaries.space(text.charAt(end))) end++;
        return (end == text.length() || ";,)]".indexOf(text.charAt(end)) >= 0)
                && value.equals(value.toUpperCase(java.util.Locale.ROOT)) && alphabetic(value, numbered);
    }
    private static boolean alphabetic(String value,boolean marked) {
        String upper=value.toUpperCase(java.util.Locale.ROOT);
        if(NEXT_FIELD.contains(upper)||PROSE.contains(upper)||!ALPHABETIC.matcher(value).matches()) return false;
        // New letter-only identifiers use one script, no transliteration or homoglyph folding.
        Character.UnicodeScript script=null;
        for(int c:value.codePoints().toArray()) if(Character.isLetter(c)) {
            var next=Character.UnicodeScript.of(c);
            if(next!=Character.UnicodeScript.LATIN && next!=Character.UnicodeScript.CYRILLIC || script!=null&&next!=script) return false;
            script=next;
        }
        boolean structured=value.indexOf('/')>=0||value.indexOf('-')>=0||value.indexOf('.')>=0||value.indexOf('_')>=0;
        return (marked || structured) && (marked || value.equals(upper));
    }
}
