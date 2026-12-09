package ru.urfu.alphamatcher.experiment;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Local inverse hypotheses, verified against pinned Petrovich forward rules. Not an identity oracle. */
public final class NameMorphology {
    public enum Case { NOM, GEN, DAT, ACC, INS, PREP }
    public record Hypothesis(String canonical, String gender, List<Case> cases, String basis) {
        public Hypothesis { cases=List.copyOf(cases); }
    }
    public record Analysis(String surface, String structure, String primary, List<Hypothesis> alternatives,
                           boolean complete, List<String> limitations) {
        public Analysis { alternatives=List.copyOf(alternatives);limitations=List.copyOf(limitations); }
        public List<String> keys() { return alternatives.stream().map(Hypothesis::canonical).distinct().toList(); }
    }
    private record Rule(String part,String gender,boolean exception,String test,List<String> mods,boolean firstWord) { }
    private static final int MAX_VARIANTS=256, MAX_WORK=4096;
    private static final List<Rule> RULES=load();
    private NameMorphology() { }
    private static List<Rule> load() {
        var result=new ArrayList<Rule>();
        try(var stream=Objects.requireNonNull(NameMorphology.class.getResourceAsStream("morphology/rules.tsv"));
            var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            for(String line;(line=reader.readLine())!=null;) {
                if(line.startsWith("#"))continue;
                String[] p=line.split("\t",-1);
                result.add(new Rule(p[0],p[1],p[2].equals("exceptions"),NameNormalizer.key(p[3]),
                        Arrays.stream(p).skip(4).limit(5).map(NameNormalizer::key).toList(),p[9].contains("first_word")));
            }
        } catch(Exception e) { throw new ExceptionInInitializerError(e); }
        return List.copyOf(result);
    }
    public static Analysis analyze(String surface) {
        String raw=NameNormalizer.key(surface).replaceFirst("^(?:ип|индивидуальный предприниматель) +","");
        if(NameNormalizer.initials(raw)) {
            String canonical=raw.replaceAll("\\. *"," ").strip().replaceAll(" +"," ");
            String[] p=canonical.split(" ");
            if(p.length==3 && p[1].length()==1 && p[2].length()==1)canonical=p[0]+" "+p[1]+". "+p[2]+".";
            return new Analysis(surface,"INITIALS",canonical,List.of(new Hypothesis(canonical,"UNKNOWN",List.of(),"Инициалы сохранены без раскрытия")),true,List.of("Инициалы не подтверждают полное ФИО"));
        }
        raw=NameNormalizer.surnameFirst(raw);
        String[] p=raw.split(" ");
        if(p.length!=3 || !raw.matches("[а-яё-]+ [а-яё-]+ [а-яё-]+") || raw.length()>240)
            return unresolved(surface,raw,"Неподдерживаемая структура или алфавит");
        var results=new LinkedHashMap<String,Hypothesis>();
        int work=0; boolean complete=true;
        outer: for(String gender:List.of("male","female")) for(Case c:Case.values()) {
            var last=inverse("lastname",p[0],gender,c);
            var first=inverse("firstname",p[1],gender,c);
            var middle=inverse("middlename",p[2],gender,c).stream()
                    .filter(s->gender.equals("male")?s.endsWith("ич"):s.endsWith("на")).toList();
            for(String l:last)for(String f:first)for(String m:middle) {
                if(++work>MAX_WORK){complete=false;break outer;}
                String candidate=l+" "+f+" "+m;
                String id=gender+":"+candidate;
                var previous=results.get(id);
                var cases=new ArrayList<Case>(previous==null?List.of():previous.cases()); cases.add(c);
                if(previous==null && results.size()>=MAX_VARIANTS){complete=false;break outer;}
                results.put(id,new Hypothesis(candidate,gender,cases,"Petrovich: обратная гипотеза и совпадающее прямое склонение всех трёх компонентов"));
            }
        }
        if(results.isEmpty())return unresolved(surface,raw,"Парадигма не установлена; исходное написание сохранено");
        var ordered=results.values().stream().sorted(Comparator.comparingInt(NameMorphology::rank).thenComparing(Hypothesis::canonical)).toList();
        String primary=ordered.getFirst().canonical();
        if(ordered.stream().anyMatch(h->h.canonical().split(" ")[1].equals(p[1])) && p[1].matches(".*ю$")
                && !primary.equals(raw)) {
            var uncertain=new ArrayList<>(ordered);uncertain.add(new Hypothesis(raw,"UNKNOWN",List.of(),"Неизвестное несклоняемое имя или смешанные падежи"));
            ordered=List.copyOf(uncertain);primary=raw;
        }
        return new Analysis(surface,"FULL_NAME",primary,ordered,complete,
                complete?List.of("Грамматические варианты не доказывают личность; происхождение и ударение неизвестны")
                        :List.of("NAME_VARIANT_LIMIT: "+MAX_VARIANTS+" вариантов / "+MAX_WORK+" комбинаций; уникальность и отсутствие не доказаны"));
    }
    private static int rank(Hypothesis h) {
        String[] p=h.canonical().split(" ");
        int score=h.cases().contains(Case.NOM)?0:2;
        if(h.gender().equals("female") && p[0].matches(".*(?:ова|ева|ина|ская|цкая)$"))score-=2;
        if(h.gender().equals("male") && p[0].matches(".*(?:ов|ев|ин|ский|цкий)$"))score-=2;
        if(h.gender().equals("female") && p[1].matches(".*[аяь]$"))score-=3;
        if(h.gender().equals("male") && p[1].matches(".*[йьбвгджзклмнпрстфхцчшщ]$"))score-=3;
        if(p[1].matches(".*(?:ию|ую|ой|ей|ом|ем)$"))score+=5;
        return score;
    }
    private static Analysis unresolved(String surface,String raw,String reason) {
        return new Analysis(surface,"UNRESOLVED",raw,List.of(new Hypothesis(raw,"UNKNOWN",List.of(),reason)),true,List.of(reason));
    }
    private static List<String> inverse(String part,String value,String gender,Case c) {
        if(value.contains("-")) {
            String[] pieces=value.split("-",-1);if(pieces.length!=2)return List.of(value);
            var result=new LinkedHashSet<String>();
            // A tagged invariant first component is permitted only in a compound name.
            for(String l:inverseSimple(part,pieces[0],gender,c,true))for(String r:inverseSimple(part,pieces[1],gender,c,false)) {
                result.add(l+"-"+r);
            }
            return List.copyOf(result);
        }
        return inverseSimple(part,value,gender,c,false);
    }
    private static List<String> inverseSimple(String part,String value,String gender,Case c,boolean first) {
        var result=new LinkedHashSet<String>();
        if(c==Case.NOM) { if(forwardSimple(part,value,gender,Case.GEN,first)!=null)result.add(value);return List.copyOf(result); }
        for(Rule r:RULES) {
            if(!eligible(r,part,gender,first))continue;
            String mod=r.mods().get(c.ordinal()-1);
            int removed=0;while(removed<mod.length()&&mod.charAt(removed)=='-')removed++;
            String added=mod.equals(".")?"":mod.substring(removed);
            if(r.test().length()<removed)continue;
            String ending=r.test().substring(0,r.test().length()-removed)+added;
            if(!value.endsWith(ending))continue;
            String canonical=value.substring(0,value.length()-ending.length())+r.test();
            if(canonical.length()<2 || canonical.length()>80)continue;
            if(value.equals(forwardSimple(part,canonical,gender,c,first)))result.add(canonical);
        }
        return List.copyOf(result);
    }
    public static String inflect(String canonical,String gender,Case c) {
        String[] p=NameNormalizer.key(canonical).split(" ");if(p.length!=3)return null;
        String l=forward("lastname",p[0],gender,c),f=forward("firstname",p[1],gender,c),m=forward("middlename",p[2],gender,c);
        return l==null||f==null||m==null?null:l+" "+f+" "+m;
    }
    private static String forward(String part,String value,String gender,Case c) {
        if(!value.contains("-"))return forwardSimple(part,value,gender,c,false);
        String[] p=value.split("-");if(p.length!=2)return null;
        String l=forwardSimple(part,p[0],gender,c,true),r=forwardSimple(part,p[1],gender,c,false);
        return l==null||r==null?null:l+"-"+r;
    }
    private static boolean eligible(Rule r,String part,String gender,boolean first) {
        // Upstream androgynous -ния/-рия/-вия carry masculine instrumental -ем.
        // Female -ия must retain the independently verified feminine -ей paradigm.
        if(part.equals("firstname") && gender.equals("female") && r.gender().equals("androgynous")
                && List.of("ния","рия","вия").contains(r.test()))return false;
        return r.part().equals(part)&&(r.gender().equals(gender)||r.gender().equals("androgynous"))&&(!r.firstWord()||first);
    }
    private static String forwardSimple(String part,String value,String gender,Case c,boolean first) {
        if(c==Case.NOM)return value;
        Rule best=null;
        for(Rule r:RULES) {
            if(!eligible(r,part,gender,first) || !(r.exception()?value.equals(r.test()):value.endsWith(r.test())))continue;
            if(best==null || r.exception()&&!best.exception() || r.exception()==best.exception()&&r.test().length()>best.test().length())best=r;
        }
        if(best==null)return null;
        String mod=best.mods().get(c.ordinal()-1);if(mod.equals("."))return value;
        int removed=0;while(removed<mod.length()&&mod.charAt(removed)=='-')removed++;
        return removed>value.length()?null:value.substring(0,value.length()-removed)+mod.substring(removed);
    }
}
