package ru.urfu.alphamatcher.matching;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.HexFormat;
import tools.jackson.databind.json.JsonMapper;

/** Versioned presentation alongside the unchanged financial audit; never parses Decision.toString(). */
final class StoredDecisionEvidence {
    private static final String PREFIX="view1:";
    private static final JsonMapper JSON=JsonMapper.builder().build();
    public record Envelope(String audit, String snapshot, String digest) { }
    static String pack(String audit, DecisionSnapshot snapshot) {
        String json=JSON.writeValueAsString(snapshot);
        return PREFIX+JSON.writeValueAsString(new Envelope(audit,json,digest(audit,json)));
    }
    private static String digest(String audit,String snapshot) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest((audit+"\n"+snapshot).getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static Envelope envelope(String stored) throws SQLException {
        try {
            var e=JSON.readValue(stored.substring(PREFIX.length()),Envelope.class);
            if (!digest(e.audit(),e.snapshot()).equals(e.digest())) throw new IllegalArgumentException();
            return e;
        } catch (RuntimeException failure) { throw new SQLException("Сохранённая диагностика повреждена.",failure); }
    }
    static String audit(String stored) throws SQLException {
        return stored.startsWith(PREFIX)?envelope(stored).audit():stored;
    }
    static DecisionSnapshot snapshot(String stored,long id,String status,Long contract) throws SQLException {
        if (!stored.startsWith(PREFIX)) return null;
        var e=envelope(stored);
        try {
            var s=JSON.readValue(e.snapshot(),DecisionSnapshot.class);
            if (s.operationId()!=id || !s.status().name().equals(status)
                    || !java.util.Objects.equals(s.proposedContractId(),contract)
                    || !e.audit().startsWith("ENGINE:"+s.engineVersion()+"\n")) throw new IllegalArgumentException();
            return s;
        } catch (RuntimeException failure) { throw new SQLException("Представление не соответствует сохранённому решению.",failure); }
    }
}
