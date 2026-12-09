package ru.urfu.alphamatcher.matching;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import ru.urfu.alphamatcher.demo.DemoOperationState.Match;
import ru.urfu.alphamatcher.demo.DemoOperationState.Query;
import ru.urfu.alphamatcher.demo.DemoPermissions;
import ru.urfu.alphamatcher.demo.DemoPermissions.Action;
import ru.urfu.alphamatcher.demo.DemoUser;
import ru.urfu.alphamatcher.experiment.MatchingModel.Status;

/** Durable, read-only financial preview in the owned JDBC catalog. */
public final class JdbcBulkPreview {
    private final int chunk = bulkSetting("alpha.bulk.preview-chunk", 64, JdbcDemoOperationLoader.PAGE_SIZE);
    private final int workers = bulkSetting("alpha.bulk.workers", 4, 8);
    // Keep the default preview on one repeatable-read snapshot across all pages.
    private final int previewWorkers = bulkSetting("alpha.bulk.preview-workers", 1, 8);
    private static final int VIEW_PAGE = 10;
    private final DataSource source;
    private final AtomicReference<String> active = new AtomicReference<>();
    private final JdbcBulkExecution execution;

    public record Job(String id, String status, long inspected, long selected, long safe,
                      long review, long absent, long skipped, String reason, long selectionToken, long manual) {
        public Job(String id,String status,long inspected,long selected,long safe,long review,long absent,long skipped,String reason,long token) {
            this(id,status,inspected,selected,safe,review,absent,skipped,reason,token,0);
        }
    }
    public record Result(long id, String reference, String status, Long contract,
                         boolean selected, boolean onManual) {
        public Result(long id,String reference,String status,Long contract,boolean selected) { this(id,reference,status,contract,selected,false); }
    }
    public record Page(Job job, long index, List<Result> rows) { }
    public record ManualResult(long selected,long queued) { }
    public ManualResult manualResult(DemoUser user,String id) {
        authorize(user);return tx(true,c -> {job(c,user,id,false);var result=JdbcBulkManual.done(c,id);return result==null?null:new ManualResult(result.selected(),result.queued());});
    }
    public record Parameters(boolean includeManual, Query filter) { }
    public record Metadata(String id,LocalDate from,LocalDate to,boolean includeProcessed,Parameters parameters,
                           java.time.LocalDateTime started) { }
    public record Counts(long safe,long review,long absent,long skipped,long manual) {
        public long manualEligible() { return safe+review+absent; }
    }
    private static final tools.jackson.databind.json.JsonMapper JSON=tools.jackson.databind.json.JsonMapper.builder().build();
    static boolean integrated(Connection c) throws SQLException {
        try(var q=c.createStatement();var r=q.executeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='bulk_preview_job' AND COLUMN_NAME='parameters_json'")) { return r.next()&&r.getInt(1)==1; }
    }
    public boolean integrated() { return tx(true,JdbcBulkPreview::integrated); }
    public String startMatching(DemoUser user,LocalDate from,LocalDate to,boolean processed,boolean manual,Query filter) {
        long started = BulkPhaseTiming.now();
        if(!integrated()) throw new IllegalStateException("Массовая обработка недоступна: хранилище заданий не подготовлено. Обратитесь к администратору.");
        String id = start(user,from,to,processed,filter,new Parameters(manual,filter),false);
        BulkPhaseTiming.mark("preview-start",id,started);
        return id;
    }
    public record HistoryState(String executionStatus,long applied,Long queued) { }
    public record HistoryPage(List<Metadata> rows,int total,int page,java.util.Map<String,HistoryState> states) { }
    public HistoryPage history(DemoUser user,int requested) {
        authorize(user);
        return tx(true,c -> {
            int total;
            try(var q=JdbcDemoRegistry.prepare(c,"SELECT COUNT(*) FROM bulk_preview_job WHERE initiator=?",List.of(user.email()));var r=q.executeQuery()){if(!r.next())throw new SQLException("Не удалось прочитать историю.");total=Math.toIntExact(r.getLong(1));}
            int page=Math.min(Math.max(0,requested),Math.max(0,Math.ceilDiv(total,10)-1));
            boolean modern=integrated(c);var rows=new ArrayList<Metadata>();var states=new java.util.HashMap<String,HistoryState>();
            String query="SELECT j.id,j.from_date,j.to_date,j.include_processed,j.started_at,"+(modern?"j.parameters_json":"NULL")+",e.status,e.applied,"+(modern?"m.queued_count":"NULL")+" FROM bulk_preview_job j LEFT JOIN bulk_execution e ON e.job_id=j.id "+(modern?"LEFT JOIN bulk_manual_execution m ON m.job_id=j.id ":"")+"WHERE j.initiator=? ORDER BY j.started_at DESC,j.id LIMIT 10 OFFSET ?";
            try(var q=JdbcDemoRegistry.prepare(c,query,List.of(user.email(),page*10L));var r=q.executeQuery()) {
                while(r.next()){var meta=historyMetadata(r);rows.add(meta);states.put(meta.id(),new HistoryState(r.getString(7),r.getLong(8),r.getObject(9,Long.class)));}
            }
            return new HistoryPage(List.copyOf(rows),total,page,java.util.Map.copyOf(states));
        });
    }
    private static Metadata historyMetadata(java.sql.ResultSet r) throws SQLException {
        Parameters settings=r.getString(6)==null?new Parameters(true,null):JSON.readValue(r.getString(6),Parameters.class);
        return new Metadata(r.getString(1),r.getObject(2,LocalDate.class),r.getObject(3,LocalDate.class),r.getBoolean(4),settings,r.getObject(5,java.time.LocalDateTime.class));
    }
    public List<Metadata> recentMetadata(DemoUser user) {
        authorize(user);return tx(true,c -> {
            boolean modern=integrated(c);var result=new ArrayList<Metadata>();
            try(var q=JdbcDemoRegistry.prepare(c,"SELECT id,from_date,to_date,include_processed,started_at,"+(modern?"parameters_json":"NULL")+" FROM bulk_preview_job WHERE initiator=? ORDER BY started_at DESC,id LIMIT 20",List.of(user.email()));var r=q.executeQuery()) {
                while(r.next())result.add(historyMetadata(r));
            }
            return List.copyOf(result);
        });
    }
    public Metadata metadata(DemoUser user,String id) {
        authorize(user);
        return tx(true,c -> {
            job(c,user,id,false);
            boolean modern=integrated(c);
            try(var q=JdbcDemoRegistry.prepare(c,"SELECT from_date,to_date,include_processed,started_at,"+(modern?"parameters_json":"NULL")+" FROM bulk_preview_job WHERE id=? AND initiator=?",List.of(id,user.email()));var r=q.executeQuery()) {
                if(!r.next())throw new IllegalArgumentException("Задание не найдено.");
                Parameters settings=r.getString(5)==null?new Parameters(true,null):JSON.readValue(r.getString(5),Parameters.class);
                return new Metadata(id,r.getObject(1,LocalDate.class),r.getObject(2,LocalDate.class),r.getBoolean(3),settings,r.getObject(4,java.time.LocalDateTime.class));
            }
        });
    }
    public Counts counts(DemoUser user,String id,boolean selectedOnly) {
        authorize(user);
        return tx(true,c -> {
            var j=job(c,user,id,false);boolean modern=integrated(c)&&j.summary().manual()>0;
            String queued=modern?"on_manual":"FALSE";
            String choice=selectedOnly?" AND (CASE WHEN override_epoch=? THEN override_value ELSE ? END)":"";
            var args=new ArrayList<Object>(List.of(id));if(selectedOnly){args.add(j.epoch());args.add(j.all());}
            long safe=0,review=0,absent=0,skipped=0,manual=0;
            try(var q=JdbcDemoRegistry.prepare(c,"SELECT decision_status,"+queued+",COUNT(*) FROM bulk_preview_row WHERE job_id=?"+choice+" GROUP BY decision_status"+(modern?",on_manual":""),args);var r=q.executeQuery()) {
                while(r.next()) { long n=r.getLong(3);if(r.getBoolean(2))manual+=n;else switch(r.getString(1)){case "SAFE" -> safe+=n;case "REVIEW" -> review+=n;case "NO_CONTRACT" -> absent+=n;case "SKIPPED" -> skipped+=n;default -> throw new SQLException("Неизвестное состояние решения.");} }
            }
            return new Counts(safe,review,absent,skipped,manual);
        });
    }


    JdbcBulkPreview(DataSource source) {
        this.source = source;
        this.execution = new JdbcBulkExecution(this);
    }

    public JdbcBulkExecution execution() { return execution; }

    static int bulkSetting(String name, int fallback, int maximum) {
        String value = System.getProperty(name);
        int setting = value == null ? fallback : Integer.parseInt(value);
        if (setting < 1 || setting > maximum) throw new IllegalArgumentException("Недопустимое значение " + name);
        return setting;
    }

    JdbcBulkMatcher matcher() throws SQLException { return new JdbcBulkMatcher(source, workers); }

    public boolean available() {
        return tx(true, c -> {
            try (var q = c.prepareStatement("""
                    SELECT COUNT(*) FROM information_schema.TABLES
                    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('bulk_preview_job','bulk_preview_row')
                    """); var r=q.executeQuery()) {
                return r.next() && r.getInt(1)==2;
            }
        });
    }

    public String start(DemoUser user, LocalDate from, LocalDate to, boolean includeProcessed) {
        return start(user, from, to, includeProcessed, null);
    }

    public String startFiltered(DemoUser user, Query filter) {
        authorize(user);
        if (JdbcDemoRegistry.outsideCatalog(filter.from(), filter.to()))
            throw new IllegalArgumentException("Укажите допустимый период.");
        LocalDate from = filter.from() == null || filter.from().isBefore(JdbcDemoRegistry.MIN_DATE)
                ? JdbcDemoRegistry.MIN_DATE : filter.from();
        LocalDate to = filter.to() == null || filter.to().isAfter(JdbcDemoRegistry.MAX_DATE)
                ? JdbcDemoRegistry.MAX_DATE : filter.to();
        return start(user, from, to, !"Не обработана".equals(filter.status()), filter);
    }

    private String start(DemoUser user, LocalDate from, LocalDate to, boolean includeProcessed, Query filter) {
        return start(user,from,to,includeProcessed,filter,new Parameters(true,filter));
    }
    private String start(DemoUser user, LocalDate from, LocalDate to, boolean includeProcessed, Query filter,Parameters parameters) {
        return start(user,from,to,includeProcessed,filter,parameters,true);
    }
    private String start(DemoUser user, LocalDate from, LocalDate to, boolean includeProcessed, Query filter,Parameters parameters,boolean initiallySelected) {
        authorize(user);
        if (from == null || to == null || JdbcDemoRegistry.outsideCatalog(from, to)
                || from.isBefore(JdbcDemoRegistry.MIN_DATE) || to.isAfter(JdbcDemoRegistry.MAX_DATE))
            throw new IllegalArgumentException("Укажите допустимый период.");
        String id = UUID.randomUUID().toString();
        if (!active.compareAndSet(null, id))
            throw new IllegalStateException("Подготовка задания уже выполняется.");
        try {
            tx(false, c -> {
                change(c, """
                        INSERT INTO bulk_preview_job(id,initiator,from_date,to_date,include_processed,status)
                        VALUES (?,?,?,?,?,'PREPARING')
                        """, id,user.email(),from,to,includeProcessed);
                if(integrated(c)) change(c,"UPDATE bulk_preview_job SET parameters_json=?,select_all=? WHERE id=?",JSON.writeValueAsString(parameters),initiallySelected,id);
                return null;
            });
            Thread.ofVirtual().name("bulk-preview-" + id).start(() -> {
                try {
                    prepare(id, from, to, includeProcessed, filter,parameters,!initiallySelected);
                } catch (RuntimeException failure) {
                    // A lost writer connection can leave PREPARING. The owner can abandon it
                    // once its heartbeat expires, without affecting any business data.
                    active.compareAndSet(id, null);
                    try { finish(id, "FAILED", "Подготовка остановлена из-за технической ошибки."); }
                    catch (RuntimeException secondary) { failure.addSuppressed(secondary); }
                    System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                            "Подготовка " + id + " завершилась технической ошибкой.", failure);
                } finally { active.compareAndSet(id, null); }
            });
            return id;
        } catch (RuntimeException failure) {
            active.compareAndSet(id, null);
            throw failure;
        }
    }

    private void prepare(String id, LocalDate from, LocalDate to, boolean includeProcessed, Query filter,Parameters parameters,boolean restrictLoaded) {
        connection(false, writer -> tx(true, reader -> {
            Long revision = JdbcBulkExecution.installed(reader) ? JdbcBulkExecution.revision(reader,false) : null;
            var matches = java.util.Map.<String, Match>of();
            if (filter != null && ("Автоматически".equals(filter.method()) || "Вручную".equals(filter.method()))) {
                var employee = JdbcBulkExecution.employee(reader, false);
                if (employee != null) matches = employee.matches();
            }
            var employee=integrated(reader)?JdbcBulkExecution.employee(reader,false):null;
            var queued=employee==null?java.util.Set.<String>of():employee.manualQueue();
            try (var matcher = new JdbcBulkMatcher(source, previewWorkers)) {
                Long cursor = null;
                while (true) {
                    List<Long> ids;
                    if (filter == null) {
                        ids = next(reader, from, to, includeProcessed, cursor);
                        cursor = ids.isEmpty() ? null : ids.getLast();
                    } else {
                        var next = JdbcDemoRegistry.nextFiltered(reader, filter, matches, revision != null, cursor, chunk);
                        ids = next.ids();
                        cursor = next.cursor();
                    }
                    if (cursor == null) break;
                    var batch = new ArrayList<Prepared>(chunk);
                    var loaded = JdbcDemoOperationLoader.byIds(reader, ids).stream()
                            .filter(row -> parameters.includeManual()||!queued.contains(row.reference()))
                            .filter(row -> filter==null||includeProcessed||!restrictLoaded||(row.operation().linkedContractId()==null&&"LOADED".equals(row.operation().status())))
                            .toList();
                    var decisions = matcher.match(reader, loaded.stream().map(row -> row.operation().id()).toList(), revision);
                    for (int i = 0; i < loaded.size(); i++) {
                        var row = loaded.get(i);
                        var decision = decisions.get(i);
                        batch.add(new Prepared(row.operation().id(), row.reference(), JdbcDemoOperationLoader.version(row),
                                decision.status(), decision.proposedContractId(), StoredDecisionEvidence.pack(decisionEvidence(decision),
                                        DecisionSnapshot.capture(decision,row.operation().purpose())),queued.contains(row.reference())));
                    }
                    if (!append(writer, id, batch)) return null;
                }
            }
            // No more matching or appends can occur. READY callers may start the next job.
            active.compareAndSet(id, null);
            write(writer,c -> {
                if (revision == null) change(c, """
                        UPDATE bulk_preview_job SET status='READY',finished_at=CURRENT_TIMESTAMP(6)
                        WHERE id=? AND status='PREPARING'
                        """,id);
                else change(c, """
                        UPDATE bulk_preview_job SET status='READY',source_revision=?,
                        finished_at=CURRENT_TIMESTAMP(6) WHERE id=? AND status='PREPARING'
                        """,revision,id);
                return null;
            });
            return null;
        }));
    }

    private record Prepared(long id, String reference, String version, Status status, Long contract, String evidence, boolean onManual) { }

    static String decisionEvidence(ru.urfu.alphamatcher.experiment.MatchingModel.Decision decision) {
        return "ENGINE:" + ru.urfu.alphamatcher.experiment.EngineBuild.VERSION + "\n" + decision + "\n" + decision.features().mentions();
    }

    private List<Long> next(Connection c, LocalDate from, LocalDate to, boolean all, Long cursor)
            throws SQLException {
        var parameters = new ArrayList<Object>();
        var query = new StringBuilder("SELECT o.id FROM operation o");
        if (!all) query.append(" JOIN operation_status s ON s.id=o.status_id");
        query.append(" WHERE o.operation_at >= ?");
        parameters.add(from.atStartOfDay());
        if (to.isBefore(JdbcDemoRegistry.MAX_DATE)) {
            query.append(" AND o.operation_at < ?");
            parameters.add(to.plusDays(1).atStartOfDay());
        }
        if (cursor != null) {
            query.append(" AND o.id > ?");
            parameters.add(cursor);
        }
        if (!all) query.append(" AND o.contract_id IS NULL AND s.code='LOADED'");
        query.append(" ORDER BY o.id LIMIT ?");
        parameters.add(chunk);
        return JdbcDemoRegistry.ids(c, query.toString(), parameters);
    }

    private boolean append(Connection writer, String id, List<Prepared> rows) throws SQLException {
        return write(writer, c -> {
            boolean modern=integrated(c);
            if (change(c, """
                    UPDATE bulk_preview_job SET inspected=inspected+?, selected_count=selected_count+IF(select_all,?,0),
                    safe_count=safe_count+?, review_count=review_count+?, absent_count=absent_count+?,
                    skipped_count=skipped_count+?, heartbeat_at=CURRENT_TIMESTAMP(6)
                    WHERE id=? AND status='PREPARING'
                    """, rows.size(),rows.size(),count(rows,Status.SAFE),count(rows,Status.REVIEW),
                    count(rows,Status.NO_CONTRACT),count(rows,Status.SKIPPED),id) != 1) return false;
            if(modern)change(c,"UPDATE bulk_preview_job SET manual_count=manual_count+? WHERE id=?",rows.stream().filter(Prepared::onManual).count(),id);
            try (var q = c.prepareStatement("""
                    INSERT INTO bulk_preview_row(job_id,operation_id,operation_reference,source_version,
                    decision_status,proposed_contract,decision
                    """+(modern?",on_manual) VALUES (?,?,?,?,?,?,?,?)":") VALUES (?,?,?,?,?,?,?)"))) {
                for (var row : rows) {
                    q.setString(1,id);
                    q.setLong(2,row.id());
                    q.setString(3,row.reference());
                    q.setString(4,row.version());
                    q.setString(5,row.status().name());
                    q.setObject(6,row.contract());
                    q.setString(7,encodeEvidence(row.evidence()));
                    if(modern)q.setBoolean(8,row.onManual());
                    q.addBatch();
                }
                q.executeBatch();
            }
            return true;
        });
    }

    private static long count(List<Prepared> rows, Status status) {
        return rows.stream().filter(r -> r.status()==status).count();
    }

    private static String encodeEvidence(String text) throws SQLException {
        if (text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 16*1024*1024)
            throw new SQLException("Диагностика превысила допустимый размер.");
        try {
            var bytes=new java.io.ByteArrayOutputStream();
            try (var gzip=new java.util.zip.GZIPOutputStream(bytes)) {
                gzip.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return "gzip1:"+java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (java.io.IOException failure) {
            throw new SQLException("Не удалось упаковать диагностические данные.",failure);
        }
    }

    static String decodeEvidence(String stored) throws SQLException {
        return StoredDecisionEvidence.audit(expandEvidence(stored));
    }

    static String expandEvidence(String stored) throws SQLException {
        if (!stored.startsWith("gzip1:")) return stored;
        int limit=16*1024*1024;
        try (var gzip=new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(
                java.util.Base64.getDecoder().decode(stored.substring(6))))) {
            byte[] bytes=gzip.readNBytes(limit+1);
            if (bytes.length>limit) throw new SQLException("Диагностика превысила допустимый размер.");
            return new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException | IllegalArgumentException failure) {
            throw new SQLException("Диагностика задания повреждена.",failure);
        }
    }

    private void finish(String id, String status, String reason) {
        tx(false, c -> {
            change(c, """
                    UPDATE bulk_preview_job SET status=?, reason=?, finished_at=CURRENT_TIMESTAMP(6)
                    WHERE id=? AND status='PREPARING'
                    """,status,reason,id);
            return null;
        });
    }

    public List<String> recent(DemoUser user) {
        authorize(user);
        return tx(true, c -> {
            try (var q = JdbcDemoRegistry.prepare(c, """
                    SELECT id FROM bulk_preview_job WHERE initiator=? ORDER BY started_at DESC,id LIMIT 20
                    """,List.of(user.email())); var rows=q.executeQuery()) {
                var ids=new ArrayList<String>();
                while (rows.next()) ids.add(rows.getString(1));
                return List.copyOf(ids);
            }
        });
    }

    public Page page(DemoUser user, String id, long requested) {
        authorize(user);
        Page page = tx(true, c -> {
            var stored = job(c,user,id,false);
            long index = Math.min(Math.max(0,requested),Math.max(0,Math.ceilDiv(stored.summary().inspected(),VIEW_PAGE)-1));
            boolean modern=integrated(c);
            try (var q = JdbcDemoRegistry.prepare(c, """
                    SELECT p.operation_id,p.operation_reference,p.decision_status,p.proposed_contract,
                           CASE WHEN p.override_epoch=? THEN p.override_value ELSE ? END,
                    """+(modern?"p.on_manual":"FALSE")+" "+"""
                    FROM (SELECT operation_id FROM bulk_preview_row FORCE INDEX (ix_bulk_preview_paging)
                          WHERE job_id=? ORDER BY operation_id LIMIT ? OFFSET ?) page_ids
                    JOIN bulk_preview_row p ON p.job_id=? AND p.operation_id=page_ids.operation_id
                    ORDER BY page_ids.operation_id
                    """,List.of(stored.epoch(),stored.all(),id,VIEW_PAGE,index*VIEW_PAGE,id));
                 var rows=q.executeQuery()) {
                var results=new ArrayList<Result>(VIEW_PAGE);
                while (rows.next()) results.add(new Result(rows.getLong(1),rows.getString(2),rows.getString(3),
                        rows.getObject(4,Long.class),rows.getBoolean(5),rows.getBoolean(6)));
                return new Page(stored.summary(),index,List.copyOf(results));
            }
        });
        if ("READY".equals(page.job().status())) BulkPhaseTiming.mark("ready-observed",id,BulkPhaseTiming.now());
        return page;
    }

    public record Detail(DecisionSnapshot snapshot, String audit) { }

    /** Reads one saved row only: no operation hydration or new matching. */
    public Detail detail(DemoUser user,String id,long operation) {
        authorize(user);
        return tx(true,c -> {
            job(c,user,id,false);
            try(var q=JdbcDemoRegistry.prepare(c,"""
                    SELECT decision_status,proposed_contract,decision FROM bulk_preview_row
                    WHERE job_id=? AND operation_id=?
                    """,List.of(id,operation)); var rows=q.executeQuery()) {
                if(!rows.next()) throw new IllegalArgumentException("Операция отсутствует в задании.");
                String stored=expandEvidence(rows.getString(3));
                return new Detail(StoredDecisionEvidence.snapshot(stored,operation,rows.getString(1),
                        rows.getObject(2,Long.class)),StoredDecisionEvidence.audit(stored));
            }
        });
    }

    public void selectAll(DemoUser user, String id, boolean selected) {
        authorize(user);
        tx(false, c -> {
            ready(job(c,user,id,true));
            JdbcBulkExecution.requireEditable(c,id);
            change(c, """
                    UPDATE bulk_preview_job SET select_all=?, selection_epoch=selection_epoch+1,
                    selected_count=IF(?,inspected,0) WHERE id=?
                    """,selected,selected,id);
            JdbcBulkExecution.changedSelection(c,id);
            return null;
        });
    }

    public void select(DemoUser user,String id,long operation,boolean selected) {
        authorize(user);tx(false,c -> {var stored=job(c,user,id,true);ready(stored);JdbcBulkExecution.requireEditable(c,id);select(c,stored,id,operation,selected);return null;});
    }
    public void selectPage(DemoUser user,String id,long requested,boolean selected) {
        authorize(user);tx(false,c -> {
            var stored=job(c,user,id,true);ready(stored);JdbcBulkExecution.requireEditable(c,id);
            long index=Math.min(Math.max(0,requested),Math.max(0,Math.ceilDiv(stored.summary().inspected(),VIEW_PAGE)-1));
            var ids=new ArrayList<Long>();
            try(var q=JdbcDemoRegistry.prepare(c,"SELECT operation_id FROM bulk_preview_row FORCE INDEX(ix_bulk_preview_paging) WHERE job_id=? ORDER BY operation_id LIMIT 10 OFFSET ?",List.of(id,index*VIEW_PAGE));var r=q.executeQuery()){while(r.next())ids.add(r.getLong(1));}
            for(long operation:ids)select(c,stored,id,operation,selected);
            return null;
        });
    }
    private void select(Connection c,Stored stored,String id,long operation,boolean selected) throws SQLException {
        boolean previous;
        try(var q=JdbcDemoRegistry.prepare(c,"SELECT CASE WHEN override_epoch=? THEN override_value ELSE ? END FROM bulk_preview_row WHERE job_id=? AND operation_id=?",List.of(stored.epoch(),stored.all(),id,operation));var rows=q.executeQuery()) {
            if(!rows.next())throw new IllegalArgumentException("Операция отсутствует в задании.");previous=rows.getBoolean(1);
        }
        if(previous!=selected) {
            change(c,"UPDATE bulk_preview_row SET override_epoch=?,override_value=? WHERE job_id=? AND operation_id=?",stored.epoch(),selected,id,operation);
            change(c,"UPDATE bulk_preview_job SET selected_count=selected_count+? WHERE id=?",selected?1:-1,id);
            JdbcBulkExecution.changedSelection(c,id);
        }
    }

    public void cancel(DemoUser user,String id) {
        authorize(user);
        tx(false,c -> {
            change(c, """
                    UPDATE bulk_preview_job SET status='CANCELLED', reason='Отменено сотрудником.',
                    finished_at=CURRENT_TIMESTAMP(6) WHERE id=? AND initiator=? AND status='PREPARING'
                    """,id,user.email());
            return null;
        });
    }

    public boolean abandonInterrupted(DemoUser user,String id) {
        authorize(user);
        return tx(false,c -> change(c, """
                UPDATE bulk_preview_job SET status='INTERRUPTED', reason='Подготовьте новое задание.',
                finished_at=CURRENT_TIMESTAMP(6) WHERE id=? AND initiator=? AND status='PREPARING'
                AND heartbeat_at<CURRENT_TIMESTAMP(6)-INTERVAL 2 MINUTE
                """,id,user.email())==1);
    }

    private record Stored(Job summary,long epoch,boolean all) { }

    private static Stored job(Connection c,DemoUser user,String id,boolean lock) throws SQLException {
        String token=JdbcBulkExecution.installed(c)?"choice_revision":"0";
        String manual=integrated(c)?"manual_count":"0";
        try (var q=JdbcDemoRegistry.prepare(c, """
                SELECT status,inspected,selected_count,safe_count,review_count,absent_count,skipped_count,
                       reason,selection_epoch,select_all,
                """+token+","+manual+" FROM bulk_preview_job WHERE id=? AND initiator=?"+(lock?" FOR UPDATE":""),
                List.of(id,user.email())); var rows=q.executeQuery()) {
            if (!rows.next()) throw new IllegalArgumentException("Задание не найдено.");
            return new Stored(new Job(id,rows.getString(1),rows.getLong(2),rows.getLong(3),
                    rows.getLong(4),rows.getLong(5),rows.getLong(6),rows.getLong(7),rows.getString(8),rows.getLong(11),rows.getLong(12)),
                    rows.getLong(9),rows.getBoolean(10));
        }
    }

    private static void authorize(DemoUser user) { DemoPermissions.require(user,Action.PREVIEW); }
    private static void ready(Stored job) {
        if (!"READY".equals(job.summary().status())) throw new IllegalStateException("Предпросмотр ещё не готов.");
    }

    @FunctionalInterface
    interface Sql<T> { T run(Connection c) throws SQLException; }

    <T> T tx(boolean readOnly,Sql<T> action) {
        return connection(readOnly,c -> complete(c,readOnly,action));
    }

    <T> T connection(boolean readOnly,Sql<T> action) {
        try (var c=source.getConnection()) {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setReadOnly(readOnly);
            c.setAutoCommit(false);
            return action.run(c);
        } catch (SQLException error) {
            throw new IllegalStateException("Не удалось сохранить или прочитать задание в базе данных.",error);
        }
    }

    static <T> T write(Connection c,Sql<T> action) throws SQLException {
        return complete(c,false,action);
    }

    private static <T> T complete(Connection c,boolean readOnly,Sql<T> action) throws SQLException {
        try {
            var result=action.run(c);
            if (readOnly) c.rollback(); else c.commit();
            return result;
        } catch (SQLException | RuntimeException error) {
            try { c.rollback(); } catch (SQLException rollback) { error.addSuppressed(rollback); }
            throw error;
        }
    }

    static int change(Connection c,String query,Object... args) throws SQLException {
        try (var q=c.prepareStatement(query)) {
            for (int i=0;i<args.length;i++) q.setObject(i+1,args[i]);
            return q.executeUpdate();
        }
    }
}
