package ru.urfu.alphamatcher.matching;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import ru.urfu.alphamatcher.demo.DemoContractService.Query;

/** Read-only directory search. This is not financial candidate discovery or authority evidence. */
final class JdbcContractDirectory {
    record Slice(List<Long> ids,int total,int page,int pages) { }
    private JdbcContractDirectory() { }
    static String normalized(String value) {
        // Same set as Java's default [\p{Z}\s], rather than ICU's broader POSIX space (e.g. U+0085).
        return "TRIM(REGEXP_REPLACE(LOWER(COALESCE("+value+",'')),'[\\\\x{0009}-\\\\x{000d} \\\\p{Z}]+',' ')) COLLATE utf8mb4_0900_bin";
    }
    private static String number(String value) {
        return "REGEXP_REPLACE(REGEXP_REPLACE("+value+",'^№ *',''),' *([/-]) *','$1')";
    }
    static Slice page(Connection c,Query query,int requested,int size)throws SQLException {
        if(size<1||size>JdbcDemoOperationLoader.PAGE_SIZE)throw new IllegalArgumentException("Недопустимый размер страницы");
        String text=Objects.toString(query.text(),"").toLowerCase(java.util.Locale.ROOT).replaceAll("[\\p{Z}\\s]+"," ").trim();
        String number=(text.startsWith("№")?text.substring(1).trim():text).replaceAll(" *([/-]) *","$1");
        boolean digits=text.matches("[0-9]+"),inn=digits&&(text.length()==10||text.length()==12);
        boolean numberOnly=digits||text.startsWith("№")||number.contains("/");
        boolean operationSort="operations".equals(query.sort());
        String joins="",fields="";
        for(String role:List.of("PAYER","RECIPIENT","BENEFICIARY")) {
            String a=role.substring(0,1).toLowerCase(java.util.Locale.ROOT),p=a+"p",cl=a+"c";
            joins+=" LEFT JOIN contract_party_role "+a+"r ON "+a+"r.code='"+role+"' LEFT JOIN contract_party "+p+" ON "+p+".contract_id=c.id AND "+p+".role_id="+a+"r.id LEFT JOIN client "+cl+" ON "+cl+".id="+p+".client_id ";
            fields+=","+JdbcDemoRegistry.partyName(p,cl)+" "+a+"_name,"+normalized(JdbcDemoRegistry.partyName(p,cl))+" "+a+"_key,COALESCE(NULLIF("+p+".inn,''),"+cl+".inn,'') COLLATE utf8mb4_0900_bin "+a+"_inn";
        }
        if(operationSort)joins+=" LEFT JOIN (SELECT contract_id,COUNT(*) n FROM operation WHERE contract_id IS NOT NULL GROUP BY contract_id) oc ON oc.contract_id=c.id ";
        String base="WITH directory AS (SELECT c.id,c.contract_number,c.contract_date,t.name subject,"+number(normalized("c.contract_number"))+" number_key"+fields+(operationSort?",COALESCE(oc.n,0) operation_count":"")+" FROM contract c JOIN contract_type t ON t.id=c.contract_type_id "+joins+"), ranked AS (SELECT directory.*,CASE WHEN ?='' THEN 5 WHEN ?='' THEN NULL WHEN number_key=? THEN 0 WHEN ? THEN CASE WHEN ? IN(p_inn,r_inn,b_inn) THEN 3 ELSE NULL END WHEN LOCATE(?,number_key)=1 THEN 1 WHEN LOCATE(?,number_key)>0 THEN 2 WHEN NOT ? AND (LOCATE(?,p_key)>0 OR LOCATE(?,r_key)>0 OR LOCATE(?,b_key)>0) THEN 4 ELSE NULL END match_rank FROM directory) ";
        var args=new ArrayList<Object>(List.of(text,number,number,inn,text,number,number,numberOnly,text,text,text));
        String where=" WHERE match_rank IS NOT NULL";
        if(query.type()!=null&&!query.type().isBlank()){where+=" AND subject COLLATE utf8mb4_0900_bin=?";args.add(query.type());}
        int total=Math.toIntExact(JdbcDemoRegistry.number(c,base+"SELECT COUNT(*) FROM ranked"+where,args));
        int pages=Math.max(1,Math.ceilDiv(total,size)),page=Math.min(Math.max(0,requested),pages-1);
        String sort=switch(Objects.toString(query.sort(),"id")) {
            case "date" -> "contract_date";
            case "subject" -> JdbcDemoRegistry.javaOrder("subject");
            case "payer" -> JdbcDemoRegistry.javaOrder("p_name");
            case "recipient" -> JdbcDemoRegistry.javaOrder("r_name");
            case "operations" -> "operation_count";
            default -> JdbcDemoRegistry.javaOrder("contract_number");
        };
        String order=(query.sort()==null?"match_rank,":"")+("date".equals(query.sort())?"contract_date IS NULL,":"")+sort+(query.descending()?" DESC":" ASC")+","+JdbcDemoRegistry.javaOrder("CONCAT('DB-',id)");
        args.add(size);args.add((long)page*size);
        return new Slice(JdbcDemoRegistry.ids(c,base+"SELECT id FROM ranked"+where+" ORDER BY "+order+" LIMIT ? OFFSET ?",args),total,page,pages);
    }
}
