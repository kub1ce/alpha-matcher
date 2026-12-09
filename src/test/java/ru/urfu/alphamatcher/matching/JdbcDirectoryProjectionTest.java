package ru.urfu.alphamatcher.matching;

import java.sql.*;
import java.lang.reflect.*;
import java.util.*;
import javax.sql.DataSource;
import com.mysql.cj.jdbc.MysqlDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import ru.urfu.alphamatcher.demo.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="I52_SOURCE_QA",matches="true")
class JdbcDirectoryProjectionTest {
    @Test void directoriesAndQueueRetainExactFactsWithoutFullCatalogHydration()throws Exception {
        var reference=JdbcSourceFactsTest.service();var state=reference.state();
        var all=reference.contracts();assertEquals(24,all.size(),"Owned runner provisions fifteen extra synthetic contracts, without granting INSERT to the application");
        var parties=reference.contractParties(all,state);var linked=reference.contractLinkedCounts(all.stream().map(DemoDataService.Contract::id).collect(java.util.stream.Collectors.toSet()),state);
        var memory=new DemoDataService(){
            @Override public List<Contract> contracts(){return all;}
            @Override public String contractNumber(Contract c){return c.name();}
            @Override public String contractDescription(Contract c){return c.type();}
            @Override public Party contractParty(Contract c,boolean payer,DemoOperationState ignored){return payer?parties.get(c.id()).payer():parties.get(c.id()).recipient();}
            @Override public int linkedCount(String id,DemoOperationState ignored){return linked.getOrDefault(id,0);}
        };
        // Prepare a real employee queue through the existing guarded write path, not SQL fabrication.
        state.queueForManual("EXP-002","Причина А",DemoUser.ISAEV.email(),null);
        state.queueForManual("EXP-003","Причина Б",DemoUser.ISAEV.email(),null);
        var source=new MysqlDataSource();source.setURL(JdbcSourceFactsTest.URL);source.setUser("ui_demo");source.setPassword(System.getenv("ALPHA_DEMO_PASSWORD"));
        var queries=new ArrayList<String>();
        DataSource guarded=(DataSource)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{DataSource.class},(p,m,a)->{
            Object value=invoke(source,m,a);if(!(value instanceof Connection c))return value;
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p2,m2,a2)->{
                if(m2.getName().equals("prepareStatement")){
                    String sql=(String)a2[0];queries.add(sql);
                    if(sql.startsWith("SELECT p.contract_id,r.code"))assertTrue(sql.contains(" WHERE p.contract_id IN ("),"Full contract-party hydration is forbidden for a read page");
                    if(sql.startsWith("SELECT c.id,c.contract_number,c.contract_date,t.name"))assertTrue(sql.contains(" WHERE c.id IN ("),"Full contract metadata hydration is forbidden for a read page");
                }
                return invoke(c,m2,a2);
            });
        });
        String prior=System.getProperty("alpha.jdbc.lazy-contract-catalog");System.setProperty("alpha.jdbc.lazy-contract-catalog","true");
        try{
            var data=new JdbcDemoDataService(guarded,System.getenv("ALPHA_DEMO_OWNER"),true);queries.clear();
            var expected=new DemoContractService(memory);
            for(String text:List.of("","D-001","D-DUP","001","9900000017","Синтетический","№ Q-0 / 25","№","not-present","Q-\u00a00 / 25","Q-\u00850 / 25"))
                for(String sort:Arrays.asList(null,"id","date","payer","recipient","subject","operations"))
                    for(boolean desc:List.of(false,true)){
                        var query=new DemoContractService.Query(text,"",sort,desc);
                        var want=expected.searchLocal(query,0,10,state);var actual=data.contractPage(query,0,10,data.state());
                        assertEquals(want,actual,"directory "+query);
                    }
            assertEquals(all.size(),data.contractCount());assertEquals(memory.contractTypes(),data.contractTypes());
            assertEquals(reference.contract("DB-101"),data.contract("DB-101"));assertNull(data.contract("DB-999999"));
            queries.clear();var page=data.contractPage(new DemoContractService.Query("","",null,false),0,10,data.state());
            var batch=data.contractParties(page.rows(),data.state());data.contractLinkedCounts(page.rows().stream().map(DemoDataService.Contract::id).collect(java.util.stream.Collectors.toSet()),data.state());
            int before=queries.size();for(var row:page.rows())new DemoContractService(data).match(row,"9900000017",batch.get(row.id()));
            assertEquals(before,queries.size(),"Ten labels must use the batch, not twenty point queries");assertTrue(before<=7,"Bounded page query count: "+before);
            var clients=new DemoClientService(reference);var ids=reference.parties().stream().map(DemoDataService.Party::id).collect(java.util.stream.Collectors.toSet());
            var counts=data.clientContractCounts(ids,data.state());
            for(String id:ids){
                var want=clients.contracts(id,state);assertEquals(want.size(),counts.getOrDefault(id,0));
                var actual=new ArrayList<DemoClientService.RelatedContract>();
                for(int index=0;index<Math.max(1,Math.ceilDiv(want.size(),10));index++){
                    var related=data.clientContractPage(id,data.state(),index,10);assertEquals(want.size(),related.total());assertTrue(related.rows().size()<=10);actual.addAll(related.rows());
                }
                assertEquals(want,actual,"related roles/order "+id);
                assertEquals(reference.beneficiaryContractIds(id),data.beneficiaryContractIds(id));
            }
            assertEquals(List.of("Причина А","Причина Б"),data.manualReasons(data.state()));
            for(String text:List.of("","EXP-002","9900000017","Синтетический","Z-404","absent","A B","A\u0085B"))
                for(String reason:List.of("","Причина А","Причина Б","absent")){
                    var want=new DemoManualReviewService(reference).searchLocal(text,reason,0,10,state);
                    assertEquals(want,data.manualPage(text,reason,0,10,data.state()),"queue "+text+"/"+reason);
                }
            var field=JdbcDemoDataService.class.getDeclaredField("contractCatalog");field.setAccessible(true);assertNull(field.get(data),"Read projections must not initialize the full catalog");
            assertEquals(0,data.manualPage("","",0,10,data.state()).rows().stream().filter(op->data.state().isLinked(op.id())).count());
        }finally{if(prior==null)System.clearProperty("alpha.jdbc.lazy-contract-catalog");else System.setProperty("alpha.jdbc.lazy-contract-catalog",prior);}
    }
    private static Object invoke(Object target,Method method,Object[] args)throws Throwable{try{return method.invoke(target,args);}catch(InvocationTargetException failure){throw failure.getCause();}}
}
