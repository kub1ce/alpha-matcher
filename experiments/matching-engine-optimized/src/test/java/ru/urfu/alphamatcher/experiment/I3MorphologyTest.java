package ru.urfu.alphamatcher.experiment;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class I3MorphologyTest {
    @ParameterizedTest @CsvSource(delimiter='|',value={
        "Соколова Артема Дмитриевича|Соколов Артем Дмитриевич",
        "Чернова Ксения Игоревна|Чернова Ксения Игоревна",
        "Громовой Любови Викторовны|Громова Любовь Викторовна",
        "Кузнецову Полину Андреевну|Кузнецова Полина Андреевна",
        "Пряникова Зульфия Ароновка|Пряникова Зульфия Ароновка",
        "Коваль Е Б|Коваль Е. Б.",
        "Гоглевой Евдокией Зековной|Гоглева Евдокия Зековна"})
    void customerExpectedPrimaryIsIndependentOfTheGenerator(String surface,String canonical) {
        var a=NameMorphology.analyze(surface);
        assertEquals(NameNormalizer.key(canonical),a.primary(),a.toString());
        assertTrue(a.complete());assertEquals(surface,a.surface());
    }
    // Manually written grammatical forms: no generated expected results and no self-oracle.
    @ParameterizedTest @CsvSource(delimiter='|',value={
        "Соколов Артем Дмитриевич|male|Соколова Артема Дмитриевича|Соколову Артему Дмитриевичу|Соколова Артема Дмитриевича|Соколовым Артемом Дмитриевичем|Соколове Артеме Дмитриевиче",
        "Громова Любовь Викторовна|female|Громовой Любови Викторовны|Громовой Любови Викторовне|Громову Любовь Викторовну|Громовой Любовью Викторовной|Громовой Любови Викторовне",
        "Толстой Николай Ильич|male|Толстого Николая Ильича|Толстому Николаю Ильичу|Толстого Николая Ильича|Толстым Николаем Ильичом|Толстом Николае Ильиче",
        "Толстая Мария Ильинична|female|Толстой Марии Ильиничны|Толстой Марии Ильиничне|Толстую Марию Ильиничну|Толстой Марией Ильиничной|Толстой Марии Ильиничне",
        "Ким Игорь Петрович|male|Кима Игоря Петровича|Киму Игорю Петровичу|Кима Игоря Петровича|Кимом Игорем Петровичем|Киме Игоре Петровиче",
        "Ким Анна Петровна|female|Ким Анны Петровны|Ким Анне Петровне|Ким Анну Петровну|Ким Анной Петровной|Ким Анне Петровне",
        "Крутых Агния Денисовна|female|Крутых Агнии Денисовны|Крутых Агнии Денисовне|Крутых Агнию Денисовну|Крутых Агнией Денисовной|Крутых Агнии Денисовне",
        "Шевченко Илья Кузьмич|male|Шевченко Ильи Кузьмича|Шевченко Илье Кузьмичу|Шевченко Илью Кузьмича|Шевченко Ильей Кузьмичом|Шевченко Илье Кузьмиче",
        "Иванов-Петров Алексей Сергеевич|male|Иванова-Петрова Алексея Сергеевича|Иванову-Петрову Алексею Сергеевичу|Иванова-Петрова Алексея Сергеевича|Ивановым-Петровым Алексеем Сергеевичем|Иванове-Петрове Алексее Сергеевиче",
        "Лось Евдокия Зековна|female|Лось Евдокии Зековны|Лось Евдокии Зековне|Лось Евдокию Зековну|Лось Евдокией Зековной|Лось Евдокии Зековне"})
    void allSixCases(String canonical,String gender,String gen,String dat,String acc,String ins,String prep) {
        var expected=List.of(canonical,gen,dat,acc,ins,prep);
        for(var c:NameMorphology.Case.values()) {
            assertEquals(NameNormalizer.key(expected.get(c.ordinal())),NameMorphology.inflect(canonical,gender,c),c.toString());
            var a=NameMorphology.analyze(expected.get(c.ordinal()));
            assertTrue(a.keys().contains(NameNormalizer.key(canonical)),c+" "+a);
        }
    }
    @Test void reorderedNamesAndTruncatedInterpretationsHaveHonestFallbackCoverage() {
        assertTrue(NameMorphology.analyze("Илье Кузьмичу Черняку").keys().contains("черняк илья кузьмич"));
        var f=new PurposeParser().parse("ФИО Иванове-Петрове Данииле-Василие Сергеевиче");
        assertEquals(1,f.names().size());
        assertFalse(f.names().getFirst().morphology().complete());
        var declared=CandidateSearch.declaredFixture(f,List.of());
        assertFalse(CandidateSearch.complete(f,declared.evidence()));
    }
    @Test void mixedCasesInitialsAndIdentityRemainSeparate() {
        assertFalse(NameNormalizer.matches("Соколова Артему Дмитриевича","Соколов Артем Дмитриевич"));
        assertFalse(NameNormalizer.matches("Коваль Е Б","Коваль Евгений Борисович"));
        assertFalse(NameNormalizer.matches("Гоглевой Евдокией Зековной","Гоглева Евдокия Зиновьевна"));
        assertEquals(NameMorphology.analyze("Громовой Любови Викторовны").keys(),NameMorphology.analyze("Громовой\u00a0Любови\tВикторовны").keys());
        assertTrue(NameMorphology.analyze("Соколова Артема Дмитриевича").alternatives().stream().allMatch(h->!h.basis().isBlank()));
    }
}
