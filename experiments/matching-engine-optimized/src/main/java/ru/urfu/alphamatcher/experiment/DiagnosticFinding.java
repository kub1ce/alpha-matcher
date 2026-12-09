package ru.urfu.alphamatcher.experiment;

import java.util.*;

/** Recorded evidence. UNKNOWN/NOT_RUN never count as a successful financial check. */
public record DiagnosticFinding(String code, State state, String subject, Map<String,String> facts,
                                String reason, Impact impact) {
    public enum State { PASS, FAIL, NOT_RUN, NOT_APPLICABLE, UNKNOWN }
    public enum Impact { REQUIRED, ADVISORY, INFORMATION }
    public DiagnosticFinding {
        Objects.requireNonNull(code);Objects.requireNonNull(state);Objects.requireNonNull(reason);
        facts=Collections.unmodifiableSortedMap(new TreeMap<>(facts));
    }
    static Map<String,String> facts(Object... pairs) {
        var result=new TreeMap<String,String>();
        for(int i=0;i<pairs.length;i+=2)result.put(String.valueOf(pairs[i]),String.valueOf(pairs[i+1]));
        return result;
    }
}
