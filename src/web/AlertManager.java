package web;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

final class AlertManager {
    private final Workspace data;
    private final String setupCode = UUID.randomUUID().toString();
    private static final String QUERY = """
        SELECT a.case_id, a.position_no, a.state, a.changed_by, a.changed_at,
               e.event_time,e.user_name,e.host_name,e.action_name,e.finding,
               o.user_id, i.name AS case_name, e.source_file,
               (SELECT COUNT(*) FROM alert_members m WHERE m.case_id=a.case_id
                       AND m.alert_no=a.position_no) AS event_count
        FROM security_alerts a JOIN log_events e
        ON e.case_id=a.case_id AND e.position_no=a.position_no
        JOIN case_owners o ON o.case_id=a.case_id
        JOIN investigations i ON a.case_id=i.id
        """;

    AlertManager(Workspace data) { this.data=data; }

    boolean needsSetup() throws SQLException {
        return data.rows("SELECT slot FROM administrators WHERE slot=1").isEmpty();
    }

    void printSetup() throws SQLException {
        if (needsSetup()) System.out.println("One-time administrator setup code: "+setupCode);
    }

    boolean isAdmin(String user) throws SQLException {
        return !user.isEmpty() && !data.rows("SELECT slot FROM administrators WHERE user_id=?",user).isEmpty();
    }

    void claim(String user,String code) throws SQLException {
        if (!needsSetup() || !MessageDigest.isEqual(setupCode.getBytes(StandardCharsets.UTF_8),
                code.strip().getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Invalid or already used setup code.");
        }
        data.update("INSERT INTO administrators VALUES(1,?)",user);
        data.audit("Administrator assigned",user);
    }

    List<Map<String,Object>> alerts(String owner) throws SQLException {
        String order=" ORDER BY CASE WHEN a.state IN ('Open','Investigating') THEN 0 ELSE 1 END, "
                     + "e.event_time DESC,a.case_id DESC,a.position_no DESC";
        return owner==null ? data.rows(QUERY+order) : data.rows(QUERY+" WHERE o.user_id=?"+order,owner);
    }

    Map<String,Object> overview() throws SQLException {
        return Map.of("alerts",alerts(null),"blocks",data.rows(
            "SELECT * FROM login_blocks WHERE expires_at>? ORDER BY expires_at DESC",Instant.now().getEpochSecond()));
    }

    boolean isBlocked(String ip) throws SQLException {
        return !data.rows("SELECT ip FROM login_blocks WHERE ip=? AND expires_at>?",
                ip,Instant.now().getEpochSecond()).isEmpty();
    }

    void change(String operator,String operation,Map<String,String> fields,String reason) throws SQLException {
        if(!isAdmin(operator)) throw new SecurityException("Administrator access required.");
        if(operation.equals("unblock")) {
            String ip=fields.get("ip");
            if(data.update("DELETE FROM login_blocks WHERE ip=?",ip)>0)
                data.audit("IP unblocked",operator+" · "+ip);
            return;
        }
        int id=Integer.parseInt(fields.get("id"));
        int pos=Integer.parseInt(fields.get("event"));
        var matches=data.rows(QUERY+" WHERE a.case_id=? AND a.position_no=? FOR UPDATE",id,pos);
        if(matches.isEmpty()) throw new IllegalArgumentException("This alert is no longer available.");
        if(operation.equals("alertStatus")) {
            String state=fields.getOrDefault("state","");
            if(!Set.of("Investigating","Resolved","False positive").contains(state))
                throw new IllegalArgumentException("Choose a valid alert status.");
            data.update("UPDATE security_alerts SET state=?,changed_by=?,changed_at=? WHERE case_id=? AND position_no=?",
                        state,operator,LocalDateTime.now().withNano(0).toString(),id,pos);
            data.audit("Alert updated",operator+" · #"+id+" event "+pos+" · "+state);
            return;
        }
        String ip=matches.get(0).get("host_name").toString();
        if(!ip.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}") ||
                Arrays.stream(ip.split("\\.")).anyMatch(n->Integer.parseInt(n)>255))
            throw new IllegalArgumentException("An IPv4 address is required.");
        if(reason.isBlank() || reason.length()>240) throw new IllegalArgumentException("Enter a reason of up to 240 characters.");
        data.update("DELETE FROM login_blocks WHERE ip=?",ip);
        data.update("INSERT INTO login_blocks VALUES(?,?,?,?)",ip,Instant.now().plusSeconds(900).getEpochSecond(),
                    operator,reason.strip());
        data.audit("IP blocked",operator+" · "+ip+" · "+reason.strip());
    }
}
