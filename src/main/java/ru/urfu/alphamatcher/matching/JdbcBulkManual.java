package ru.urfu.alphamatcher.matching;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import ru.urfu.alphamatcher.demo.DemoOperationState;
import ru.urfu.alphamatcher.demo.DemoPermissions;
import ru.urfu.alphamatcher.demo.DemoUser;
import static ru.urfu.alphamatcher.matching.JdbcBulkPreview.change;
import static ru.urfu.alphamatcher.matching.JdbcDemoRegistry.prepare;

/** Atomic queue/audit action. It never writes financial links or fabricates an engine decision. */
final class JdbcBulkManual {
    record Result(long selected,long queued) { }
    record Locked(long selected,long epoch,boolean all,long revision,long considered,java.time.LocalDate from,java.time.LocalDate to,boolean processed,boolean includeManual) { }
    static Result done(Connection c,String id) throws SQLException {return done(c,id,false);}
    static Result done(Connection c,String id,boolean lock) throws SQLException {
        if(!JdbcBulkPreview.integrated(c))return null;
        try(var q=prepare(c,"SELECT selected_count,queued_count FROM bulk_manual_execution WHERE job_id=?"+(lock?" FOR UPDATE":""),List.of(id));var r=q.executeQuery()) {
            return r.next()?new Result(r.getLong(1),r.getLong(2)):null;
        }
    }
    static Locked lock(Connection c,DemoUser user,String id,long token) throws SQLException {
        DemoPermissions.require(user,DemoPermissions.Action.QUEUE_MANUAL);
        if(!JdbcBulkPreview.integrated(c))throw new IllegalStateException("Передача на ручной разбор недоступна: хранилище заданий не подготовлено. Обратитесь к администратору.");
        try(var q=prepare(c,"SELECT status,selected_count,selection_epoch,select_all,source_revision,choice_revision,inspected,parameters_json,from_date,to_date,include_processed FROM bulk_preview_job WHERE id=? AND initiator=? FOR UPDATE",List.of(id,user.email()));var r=q.executeQuery()) {
            if(!r.next())throw new IllegalArgumentException("Задание не найдено.");
            if(r.getLong(6)!=token)throw new IllegalStateException("Выбор изменился. Подтвердите его заново.");
            if(done(c,id,true)!=null)return null;
            JdbcBulkExecution.requireEditable(c,id);
            if(!"READY".equals(r.getString(1))||r.getLong(2)==0||r.getObject(5)==null)throw new IllegalStateException("Подготовьте актуальный предпросмотр и выберите операции.");
            if(r.getString(8)==null)throw new IllegalStateException("Для ручной передачи исторического задания подготовьте новый предпросмотр.");
            return new Locked(r.getLong(2),r.getLong(3),r.getBoolean(4),r.getLong(5),r.getLong(7),r.getObject(9,java.time.LocalDate.class),r.getObject(10,java.time.LocalDate.class),r.getBoolean(11),tools.jackson.databind.json.JsonMapper.builder().build().readValue(r.getString(8),JdbcBulkPreview.Parameters.class).includeManual());
        }
    }
    static Result queue(Connection c,DemoUser user,String id,Locked job,DemoOperationState state,javax.sql.DataSource source) throws SQLException {
        if(JdbcBulkExecution.revision(c,true)!=job.revision())throw new IllegalStateException("Источник изменился после предпросмотра.");
        var references=new ArrayList<String>();long processed=0;Long cursor=null;
        try(var matcher=new JdbcBulkMatcher(source,1)) {
            // The serial matcher uses the current writer only; no independent snapshot is opened.
            while(true) {
                if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Передача прервана; изменения отменены.");
                var args=new ArrayList<Object>(List.of(id,job.epoch(),job.all()));if(cursor!=null)args.add(cursor);
                String sql="SELECT operation_id,operation_reference,source_version,decision_status,proposed_contract,decision,on_manual FROM bulk_preview_row WHERE job_id=? AND (CASE WHEN override_epoch=? THEN override_value ELSE ? END)"+(cursor==null?"":" AND operation_id>?")+" ORDER BY operation_id LIMIT 64";
                var rows=new ArrayList<Saved>();
                try(var q=prepare(c,sql,args);var r=q.executeQuery()) {while(r.next())rows.add(new Saved(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getObject(5,Long.class),StoredDecisionEvidence.audit(JdbcBulkPreview.expandEvidence(r.getString(6))),r.getBoolean(7)));}
                if(rows.isEmpty())break;
                var ids=rows.stream().map(Saved::id).toList();var hydrated=JdbcDemoOperationLoader.byIds(c,ids);var decisions=matcher.match(c,ids,null);
                if(hydrated.size()!=rows.size()||decisions.size()!=rows.size())throw new IllegalStateException("Состав операций изменился.");
                for(int i=0;i<rows.size();i++) {
                    var row=rows.get(i);var d=decisions.get(i);
                    if(!row.version().equals(JdbcDemoOperationLoader.version(hydrated.get(i)))||!row.audit().equals(JdbcBulkPreview.decisionEvidence(d))||!row.status().equals(d.status().name())||!Objects.equals(row.contract(),d.proposedContractId()))throw new IllegalStateException("Решение изменилось после предпросмотра.");
                    if(row.manual()!=state.isManualQueued(row.reference()))throw new IllegalStateException("Состояние ручной очереди изменилось. Подготовьте новый предпросмотр.");
                    if(!"SKIPPED".equals(row.status())&&!state.isLinked(row.reference())&&!state.isManualQueued(row.reference())) {
                        String reason=d.checks().stream().filter(check -> !check.passed()).map(check -> check.explanation()).collect(java.util.stream.Collectors.joining("; "));
                        if(state.queueForManual(row.reference(),reason.isBlank()?"Передано сотрудником из предпросмотра":reason,user.email(),id))references.add(row.reference());
                    }
                }
                processed+=rows.size();cursor=rows.getLast().id();
            }
        }
        if(processed!=job.selected())throw new SQLException("Не сходится состав выбранных операций.");
        if(references.isEmpty())throw new IllegalArgumentException("Выбранные операции уже обработаны или находятся в очереди.");
        state.recordRun(new DemoOperationState.BatchRun(id,DemoOperationState.now(),user.email(),job.from(),job.to(),Math.toIntExact(job.considered()),Math.toIntExact(job.selected()),references.size(),0,references.size(),Math.toIntExact(job.selected()-references.size()),0,0,0,"Передача на ручной разбор",List.copyOf(references),job.processed(),job.includeManual()));
        change(c,"INSERT INTO bulk_manual_execution(job_id,actor,selected_count,queued_count) VALUES(?,?,?,?)",id,user.email(),job.selected(),references.size());
        return new Result(job.selected(),references.size());
    }
    private record Saved(long id,String reference,String version,String status,Long contract,String audit,boolean manual) { }
}
