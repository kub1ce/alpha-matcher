package ru.urfu.alphamatcher.matching;

import java.sql.*;
import java.time.*;
import java.lang.reflect.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import com.mysql.cj.jdbc.MysqlDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import ru.urfu.alphamatcher.demo.DemoUser;
import static org.junit.jupiter.api.Assertions.*;

/** Owned 20-row JDBC fixture. Read boundaries are enforced at the driver, not mocked results. */
@EnabledIfEnvironmentVariable(named="I4_SAVED_QA",matches="true")
class I4SavedDecisionIntegrationTest {
    private static final String URL="jdbc:mysql://127.0.0.1:33368/alpha_matcher_ui_demo?useSSL=false&allowPublicKeyRetrieval=true";
    @Test void savedEvidenceMatchesOrdinaryDecisionAndDetailCannotReadBusinessTables() throws Exception {
        var original=new MysqlDataSource();original.setURL(URL);original.setUser("ui_demo");original.setPassword(System.getenv("ALPHA_DEMO_PASSWORD"));
        var guarded=new AtomicBoolean();
        DataSource source=(DataSource)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{DataSource.class},(p,m,a)->{
            Object value=invoke(original,m,a);
            if(!(value instanceof Connection connection))return value;
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p2,m2,a2)->{
                if(guarded.get() && m2.getName().equals("prepareStatement")) {
                    String sql=(String)a2[0];
                    assertTrue(sql.stripLeading().startsWith("SELECT"),sql);
                    assertTrue(sql.contains("FROM bulk_preview_job")||sql.contains("FROM bulk_preview_row")
                            || sql.contains("FROM information_schema.tables"),sql);
                }
                return invoke(connection,m2,a2);
            });
        });
        var jobs=new JdbcBulkPreview(source);
        String id=jobs.start(DemoUser.ROZHKOV,LocalDate.of(2026,10,1),LocalDate.of(2026,10,31),true);
        assertTimeoutPreemptively(Duration.ofSeconds(30),()->{
            while(jobs.page(DemoUser.ROZHKOV,id,0).job().status().equals("PREPARING"))Thread.sleep(50);
        });
        assertEquals("READY",jobs.page(DemoUser.ROZHKOV,id,0).job().status());
        var ordinary=new JdbcDemoDataService(URL,"ui_demo",System.getenv("ALPHA_DEMO_PASSWORD"),System.getenv("ALPHA_DEMO_OWNER"),true);
        var statuses=new java.util.HashSet<String>();
        for(int page=0;page<2;page++)for(var row:jobs.page(DemoUser.ROZHKOV,id,page).rows()) {
            var saved=jobs.detail(DemoUser.ROZHKOV,id,row.id());
            var decision=ordinary.analyze(row.reference());
            assertEquals(DecisionSnapshot.capture(decision,saved.snapshot().original()),saved.snapshot(),row.reference());
            assertEquals(JdbcBulkPreview.decisionEvidence(decision),saved.audit());
            statuses.add(row.status());
        }
        assertTrue(statuses.containsAll(java.util.Set.of("SAFE","REVIEW","NO_CONTRACT","SKIPPED")),statuses.toString());
        var positive=jobs.detail(DemoUser.ROZHKOV,id,1).snapshot();
        assertEquals(ru.urfu.alphamatcher.experiment.MatchingModel.Status.SAFE,positive.status());
        assertEquals(101L,positive.proposedContractId());assertEquals(java.util.List.of(101L),positive.candidateIds());
        assertTrue(positive.diagnostics().stream().anyMatch(f->f.code().equals("INN_DATABASE_CLIENT")
                && f.state()==ru.urfu.alphamatcher.experiment.DiagnosticFinding.State.PASS && f.facts().get("clientIds").equals("[1]")));
        var before=jobs.detail(DemoUser.ROZHKOV,id,1);
        try(var c=original.getConnection();var q=c.prepareStatement("UPDATE operation SET payment_purpose=?,updated_at=updated_at WHERE id=1")) {
            q.setString(1,"Новое назначение после предпросмотра");q.executeUpdate();
            try {
                guarded.set(true);
                assertEquals(before,jobs.detail(DemoUser.ROZHKOV,id,1));
                assertThrows(IllegalArgumentException.class,()->jobs.detail(DemoUser.ISAEV,id,1));
                assertThrows(IllegalArgumentException.class,()->jobs.detail(DemoUser.ROZHKOV,id,999999));
            } finally {
                guarded.set(false);q.setString(1,before.snapshot().original());q.executeUpdate();
            }
            try(var check=c.createStatement();var r=check.executeQuery("SELECT contract_id,(SELECT COUNT(*) FROM bulk_execution_result) FROM operation WHERE id=1")) {
                assertTrue(r.next());assertNull(r.getObject(1));assertEquals(0,r.getInt(2));
            }
        }
    }
    private static Object invoke(Object target,Method method,Object[] arguments) throws Throwable {
        try{return method.invoke(target,arguments);}catch(InvocationTargetException e){throw e.getCause();}
    }
}
