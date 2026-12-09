package ru.urfu.alphamatcher.experiment;

import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

/** Raw UTF-16 spans must change under whitespace edits; financial features and typed values must not. */
final class ParserAssertions {
    static void equivalent(PurposeParser.Features a,PurposeParser.Features b) {
        assertEquals(core(a),core(b));
        assertEquals(values(a.paymentDetails()),values(b.paymentDetails()));
    }
    private static PurposeParser.Features core(PurposeParser.Features f) {
        return new PurposeParser.Features(f.normalized(),f.inns(),f.invalidInns(),f.contractNumbers(),f.thirdParty(),f.issues(),f.names(),f.organizations(),f.roleClaims(),f.contractReferences(),f.contractAnalysis());
    }
    private static Object values(PaymentDetails p) {
        return Arrays.asList(
            p.documents().stream().map(d->Arrays.asList(d.kind(),d.type(),d.number(),d.numberAlternatives(),d.numberState(),d.date()==null?null:d.date().value(),d.date()==null?null:d.date().state())).toList(),
            p.periods().stream().map(d->Arrays.asList(d.kind(),d.from(),d.to(),d.state())).toList(),
            p.amounts().stream().map(d->Arrays.asList(d.kind(),d.value(),d.format(),d.currency())).toList(),
            p.taxes().stream().map(d->Arrays.asList(d.exempt(),d.rate(),d.amount()==null?null:d.amount().value(),d.amount()==null?null:d.amount().format(),d.amount()==null?null:d.amount().currency(),d.mode())).toList(),
            p.participants().stream().map(d->Arrays.asList(d.kind(),d.key(),d.canonicalHypotheses())).toList(),
            p.roles().stream().map(d->Arrays.asList(d.role(),key(d.participant()),d.certainty(),d.context(),d.bankRoleHint())).toList(),
            p.innValues().stream().map(d->Arrays.asList(d.normalized(),d.format(),d.checksum(),key(d.participant()),d.actualDigits(),d.calculatedDigits())).toList(),p.paymentKinds());
    }
    private static String key(String s) {return s==null?null:NameNormalizer.organizationKey(s);}
}
