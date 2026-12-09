package ru.urfu.alphamatcher.matching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Readback of the actual browser action, never invokes a substitute apply/queue path. */
@EnabledIfEnvironmentVariable(named="I52_MAIN_UI_SQL_QA",matches="true")
class JdbcMainUiPersistenceTest {
    @Test void browserActionsHaveExactPersistentEffectsAndOriginalAuthors()throws Exception {
        var data=JdbcSourceFactsTest.service();var state=data.state();
        assertEquals("DB-101",state.match("EXP-001").contractId());
        assertNull(state.match("EXP-002"));assertNull(state.match("EXP-003"));
        assertTrue(state.isManualQueued("EXP-002"));assertTrue(state.isManualQueued("EXP-003"));
        try(var c=JdbcSourceFactsTest.open();var q=c.createStatement();var r=q.executeQuery("SELECT job_id,actor,selected_count,queued_count,recorded_at FROM bulk_manual_execution")) {
            assertTrue(r.next());String id=r.getString(1);assertEquals("s.isaev@bank.internal",r.getString(2));assertEquals(2,r.getLong(3));assertEquals(2,r.getLong(4));assertNotNull(r.getTimestamp(5));
            var events=state.auditEvents().stream().filter(a->id.equals(a.runId())).toList();
            assertEquals(java.util.Set.of("EXP-002","EXP-003"),events.stream().map(a->a.operationId()).collect(java.util.stream.Collectors.toSet()));
            assertEquals(2,events.size());assertTrue(events.stream().allMatch(a->"Исаев Савелий Дмитриевич".equals(a.actor())&&a.time()!=null),"UI audit retains the original employee's display name; the ledger retains their email");
            assertFalse(r.next());
        }
        try(var c=JdbcSourceFactsTest.open();var q=c.createStatement();var r=q.executeQuery("SELECT job_id FROM bulk_execution WHERE applied=1")) {
            assertTrue(r.next());String id=r.getString(1);
            assertTrue(data.recentRuns().stream().anyMatch(run->run.id().equals(id)&&run.total()==1&&run.matched()==1));
            var history=data.bulkPreview().history(ru.urfu.alphamatcher.demo.DemoUser.ISAEV,0);
            assertNotNull(history.states().get(id));assertEquals(1,history.states().get(id).applied());
            assertFalse(r.next());
        }
    }
}
