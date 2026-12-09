package ru.urfu.alphamatcher.matching;

import java.lang.reflect.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import com.mysql.cj.jdbc.MysqlDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import ru.urfu.alphamatcher.demo.DemoUser;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="I51_WORKFLOW_QA",matches="true")
class JdbcMatchingWorkflowTest {
    static final String URL="jdbc:mysql://127.0.0.1:33368/alpha_matcher_ui_demo?useSSL=false&allowPublicKeyRetrieval=true";
    static final DemoUser OWNER=DemoUser.ROZHKOV;
    static final LocalDate FROM=LocalDate.of(2026,10,1),TO=LocalDate.of(2026,10,31);
    @BeforeEach void resetEmployeeOnly() throws Exception {sql("UPDATE ui_demo_state SET employee_snapshot=NULL WHERE id=1");}
    static Connection connection()throws SQLException{return DriverManager.getConnection(URL,"ui_demo",System.getenv("ALPHA_DEMO_PASSWORD"));}
    static void sql(String text)throws SQLException{try(var c=connection();var s=c.createStatement()){s.executeUpdate(text);}}
    static String scalar(String text)throws SQLException{try(var c=connection();var s=c.createStatement();var r=s.executeQuery(text)){assertTrue(r.next());return r.getString(1);}}
    static JdbcDemoDataService data()throws Exception{return new JdbcDemoDataService(URL,"ui_demo",System.getenv("ALPHA_DEMO_PASSWORD"),System.getenv("ALPHA_DEMO_OWNER"),true);}
    static String ready(JdbcBulkPreview jobs,boolean manual)throws Exception {
        String id=jobs.startMatching(OWNER,FROM,TO,true,manual,null);
        assertTimeoutPreemptively(Duration.ofSeconds(40),()->{while("PREPARING".equals(jobs.page(OWNER,id,0).job().status()))Thread.sleep(30);});
        assertEquals("READY",jobs.page(OWNER,id,0).job().status());return id;
    }
    @Test void parametersSelectionQueueExclusionAndSavedDecisions()throws Exception {
        var d=data();d.state().queueForManual("EXP-002","Synthetic queue control",OWNER.email(),null);
        var jobs=d.bulkPreview();String filtered=ready(jobs,false);
        assertEquals(19,jobs.page(OWNER,filtered,0).job().inspected());assertEquals(0,jobs.page(OWNER,filtered,0).job().selected());
        assertFalse(jobs.metadata(OWNER,filtered).parameters().includeManual());
        String all=ready(jobs,true);assertEquals(20,jobs.page(OWNER,all,0).job().inspected());assertEquals(1,jobs.page(OWNER,all,0).job().manual());
        assertTrue(jobs.page(OWNER,all,0).rows().stream().filter(r->r.id()==2).findFirst().orElseThrow().onManual());
        jobs.selectPage(OWNER,all,0,true);assertEquals(10,jobs.page(OWNER,all,0).job().selected());
        jobs.select(OWNER,all,1,false);assertEquals(9,jobs.page(OWNER,all,0).job().selected());
        jobs.selectAll(OWNER,all,true);jobs.select(OWNER,all,2,false);assertEquals(19,jobs.page(OWNER,all,1).job().selected());
        assertEquals(0,jobs.counts(OWNER,all,true).manual());assertEquals(1,jobs.counts(OWNER,all,false).manual());
        var reopened=data().bulkPreview();assertEquals(jobs.metadata(OWNER,all),reopened.metadata(OWNER,all));assertFalse(reopened.page(OWNER,all,0).rows().get(1).selected());
        var filter=new ru.urfu.alphamatcher.demo.DemoOperationState.Query("EXP-001",FROM,TO,"","","date",true);
        String narrow=jobs.startMatching(OWNER,FROM,TO,true,false,filter);
        assertTimeoutPreemptively(Duration.ofSeconds(30),()->{while("PREPARING".equals(jobs.page(OWNER,narrow,0).job().status()))Thread.sleep(30);});
        assertEquals(1,jobs.page(OWNER,narrow,0).job().inspected());assertEquals(filter,data().bulkPreview().metadata(OWNER,narrow).parameters().filter());
        var pageMetadata=d.bulkPresentations(OWNER,all,0);assertEquals(10,pageMetadata.size());
        assertFalse(pageMetadata.get(1L).amountKnown());
        try {
            sql("UPDATE operation SET amount_rub=0 WHERE id=1");
            var zero=d.bulkPresentations(OWNER,all,0).get(1L);assertTrue(zero.amountKnown());assertEquals(0,zero.operation().amount().signum());
        }finally{sql("UPDATE operation SET amount_rub=NULL WHERE id=1");}
        var saved=jobs.detail(OWNER,all,1);assertEquals(101L,saved.snapshot().proposedContractId());
        assertEquals(saved,reopened.detail(OWNER,all,1));assertThrows(IllegalArgumentException.class,()->jobs.page(DemoUser.ISAEV,all,0));
    }
    @Test void concurrentManualConfirmationIsIdempotentAndKeepsAudit()throws Exception {
        var d=data();var jobs=d.bulkPreview();String id=ready(jobs,false);jobs.select(OWNER,id,2,true);jobs.select(OWNER,id,3,true);
        long token=jobs.page(OWNER,id,0).job().selectionToken();String before=jobs.detail(OWNER,id,2).audit();
        var other=data();var latch=new CountDownLatch(1);
        try(var threads=Executors.newFixedThreadPool(2)) {
            var first=threads.submit(()->{latch.await();return d.queueBulkManual(OWNER,id,token);});
            var second=threads.submit(()->{latch.await();return other.queueBulkManual(OWNER,id,token);});latch.countDown();
            assertEquals(2,first.get(30,TimeUnit.SECONDS).queued());assertEquals(2,second.get(30,TimeUnit.SECONDS).queued());
        }
        assertEquals(2,data().queueBulkManual(OWNER,id,token).queued());
        assertEquals("1",scalar("SELECT COUNT(*) FROM bulk_manual_execution WHERE job_id='"+id+"'"));
        var restored=data().state();assertTrue(restored.isManualQueued("EXP-002"));assertTrue(restored.isManualQueued("EXP-003"));
        assertEquals(2,restored.auditEvents().stream().filter(a->id.equals(a.runId())&&a.action().equals("Постановка на ручной разбор")).count());
        assertTrue(restored.auditEvents().stream().filter(a->id.equals(a.runId())).allMatch(a->OWNER.email().equals(a.actor())));
        assertEquals(before,jobs.detail(OWNER,id,2).audit());assertEquals("0",scalar("SELECT COUNT(*) FROM operation WHERE id IN (2,3) AND contract_id IS NOT NULL"));
        assertThrows(IllegalStateException.class,()->jobs.selectAll(OWNER,id,false));assertThrows(IllegalStateException.class,()->jobs.execution().authorize(OWNER,id,token));
        assertThrows(IllegalArgumentException.class,()->data().queueBulkManual(DemoUser.ISAEV,id,token));
    }
    @Test void failureAndInterruptionRollbackQueueLedgerAndAuditThenAllowRetry()throws Exception {
        var trigger=new AtomicBoolean();var interrupt=new AtomicBoolean();var original=new MysqlDataSource();original.setURL(URL);original.setUser("ui_demo");original.setPassword(System.getenv("ALPHA_DEMO_PASSWORD"));
        DataSource guarded=(DataSource)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{DataSource.class},(p,m,a)->{
            var value=invoke(original,m,a);if(!(value instanceof Connection c))return value;
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p2,m2,a2)->{
                var result=invoke(c,m2,a2);
                if(!m2.getName().equals("prepareStatement"))return result;
                String query=(String)a2[0];var statement=(PreparedStatement)result;
                return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{PreparedStatement.class},(p3,m3,a3)->{
                    var answer=invoke(statement,m3,a3);
                    if(m3.getName().equals("executeUpdate")&&query.startsWith("INSERT INTO bulk_manual_execution")&&trigger.getAndSet(false))throw new SQLException("Synthetic failure after ledger INSERT");
                    if(m3.getName().equals("executeUpdate")&&query.startsWith("UPDATE ui_demo_state")&&interrupt.getAndSet(false))Thread.currentThread().interrupt();
                    return answer;
                });
            });
        });
        var d=new JdbcDemoDataService(guarded,System.getenv("ALPHA_DEMO_OWNER"),true);var jobs=d.bulkPreview();String id=ready(jobs,false);jobs.select(OWNER,id,3,true);long token=jobs.page(OWNER,id,0).job().selectionToken();
        String employee=scalar("SELECT HEX(employee_snapshot) FROM ui_demo_state WHERE id=1");trigger.set(true);
        assertThrows(IllegalStateException.class,()->d.queueBulkManual(OWNER,id,token));assertEquals(employee,scalar("SELECT HEX(employee_snapshot) FROM ui_demo_state WHERE id=1"));assertFalse(d.state().isManualQueued("EXP-003"));assertNull(jobs.manualResult(OWNER,id));
        interrupt.set(true);try{assertThrows(IllegalStateException.class,()->d.queueBulkManual(OWNER,id,token));}finally{Thread.interrupted();}
        assertNull(jobs.manualResult(OWNER,id));assertFalse(data().state().isManualQueued("EXP-003"));
        assertEquals(1,data().queueBulkManual(OWNER,id,token).queued());assertEquals(1,data().state().auditEvents().stream().filter(a->id.equals(a.runId())).count());
    }
    @Test void staleSelectionAndSourceFailClosed()throws Exception {
        var d=data();var jobs=d.bulkPreview();String id=ready(jobs,false);long old=jobs.page(OWNER,id,0).job().selectionToken();jobs.select(OWNER,id,3,true);
        assertThrows(IllegalStateException.class,()->d.queueBulkManual(OWNER,id,old));
        long token=jobs.page(OWNER,id,0).job().selectionToken();sql("UPDATE contract SET updated_at=CURRENT_TIMESTAMP(6) WHERE id=101");
        assertThrows(IllegalStateException.class,()->d.queueBulkManual(OWNER,id,token));assertNull(jobs.manualResult(OWNER,id));assertFalse(data().state().isManualQueued("EXP-003"));
    }
    @Test void historyKeepsRunsOlderThanRecentWindowAndPaginatesOnServer()throws Exception {
        var jobs=data().bulkPreview();int before=jobs.history(OWNER,0).total();var created=new HashSet<String>();
        var filter=new ru.urfu.alphamatcher.demo.DemoOperationState.Query("EXP-001",FROM,TO,"","","date",true);
        for(int i=0;i<21;i++) {
            String id=jobs.startMatching(OWNER,FROM,TO,true,false,filter);created.add(id);
            assertTimeoutPreemptively(Duration.ofSeconds(30),()->{while("PREPARING".equals(jobs.page(OWNER,id,0).job().status()))Thread.sleep(20);});
        }
        assertEquals(before+21,jobs.history(OWNER,0).total());assertEquals(10,jobs.history(OWNER,0).rows().size());
        var all=new HashSet<String>();for(int page=0;page<Math.ceilDiv(before+21,10);page++)for(var row:jobs.history(OWNER,page).rows())assertTrue(all.add(row.id()));
        assertTrue(all.containsAll(created));assertTrue(jobs.recent(OWNER).size()<created.size());
        assertEquals(0,jobs.history(DemoUser.ISAEV,0).total());
    }
    private static Object invoke(Object target,Method method,Object[] args)throws Throwable{try{return method.invoke(target,args);}catch(InvocationTargetException failure){throw failure.getCause();}}
}
