package web;

import correlation.*;
import database.*;
import exceptions.InvalidLogException;
import investigation.Investigation;
import logs.*;
import reports.ReportGenerator;
import java.io.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

final class Workspace {
    private final Connection db;
    final AlertManager alerts = new AlertManager(this);
    private final InvestigationDAO cases = new InvestigationDAO();
    Workspace(Connection db) { this.db = db; }

    List<Map<String,Object>> rows(String sql, Object... args) throws SQLException {
        List<Map<String,Object>> result = new ArrayList<>();
        try (PreparedStatement q = db.prepareStatement(sql)) {
            for (int i=0; i<args.length; i++) q.setObject(i+1,args[i]);
            try (ResultSet r=q.executeQuery()) {
                while (r.next()) {
                    Map<String,Object> row=new LinkedHashMap<>();
                    for(int i=1;i<=r.getMetaData().getColumnCount();i++)
                        row.put(r.getMetaData().getColumnLabel(i).toLowerCase(Locale.ROOT), r.getObject(i));
                    result.add(row);
                }
            }
        }
        return result;
    }

    int update(String sql,Object... args) throws SQLException {
        try(PreparedStatement q=db.prepareStatement(sql)) {
            for(int i=0;i<args.length;i++) q.setObject(i+1,args[i]);
            return q.executeUpdate();
        }
    }

    void audit(String action,String detail) throws SQLException {
        update("INSERT INTO audit_logs(stamp,actor,action,detail) VALUES(?,?,?,?)",
            LocalDateTime.now().withNano(0).toString(),System.getProperty("user.name","Local user"),action,detail);
    }

    Object snapshot(String user) throws SQLException {
        return Map.of("alerts",alerts.alerts(user),"admin",alerts.isAdmin(user),"cases",rows("SELECT i.id,i.name,i.status FROM investigations i JOIN case_owners o ON o.case_id=i.id WHERE o.user_id=? ORDER BY i.id DESC",user),
            "events",rows("""
                SELECT e.case_id,e.position_no,e.event_time,e.user_name,e.host_name,e.action_name,e.detail,
                  e.finding, e.source_file,e.source_line, COALESCE(i.priority,'INFO') severity,
                  c.note, am.alert_no, COALESCE(alert.state,s.state,CASE WHEN a.case_id IS NULL THEN 'Open' ELSE 'Reviewed' END) event_state, CASE WHEN a.case_id IS NULL THEN 'Open' ELSE 'Reviewed' END alert_status
                FROM log_events e LEFT JOIN incidents i ON i.case_id=e.case_id AND i.incident_no=e.incident_no
                LEFT JOIN evidence_context c ON c.case_id=e.case_id AND c.position_no=e.position_no
                LEFT JOIN alert_members am ON am.case_id=e.case_id AND am.position_no=e.position_no
                LEFT JOIN security_alerts alert ON alert.case_id=e.case_id AND alert.position_no=am.alert_no
                LEFT JOIN event_status s ON s.case_id=e.case_id AND s.position_no=e.position_no
                LEFT JOIN reviewed_alerts a ON a.case_id=e.case_id AND a.position_no=e.position_no
                JOIN case_owners owner_row ON owner_row.case_id=e.case_id AND owner_row.user_id=?
                ORDER BY e.event_time DESC,e.case_id DESC,e.position_no
                """,user));
    }

    Object create(String filename,String body,boolean sample,String title,String owner) throws Exception {
        Investigation item=new Investigation(title);
        if(sample) {
            LogImporter importer=new LogImporter();
            for(File f:LogImporter.createSamples()) importer.read(f,item.events,item.warnings);
        } else {
            FileLogParse parser=new FileLogParse();
            try(BufferedReader reader=new BufferedReader(new StringReader(body))) {
                int line=0; String row;
                while((row=reader.readLine())!=null) {
                    if(++line>5000) throw new IllegalArgumentException("Maximum 5,000 lines per upload.");
                    if(line==1 && row.startsWith("\uFEFF")) row=row.substring(1);
                    if(row.isBlank() || row.stripLeading().startsWith("#")) continue;
                    try {item.events.add(parser.parse(row,filename,line));}
                    catch(InvalidLogException e){item.warnings.add(filename+":"+line+" - "+e.getMessage());}
                }
            }
        }
        if(item.events.isEmpty()) throw new IllegalArgumentException("No valid events. "+(item.warnings.isEmpty()?"The log is empty.":item.warnings.get(0)));
        new TimeLineBuilder().sort(item.events);
        Map<List<String>,String> previous=new HashMap<>();
        for(var row:rows("""
            SELECT user_name,host_name,action_name,COUNT(DISTINCT case_id) n,MAX(case_id) latest
            FROM log_events WHERE case_id IN (SELECT case_id FROM case_owners WHERE user_id=?) AND finding<>'' GROUP BY user_name,host_name,action_name
            """,owner)) {
            previous.put(List.of(row.get("user_name").toString(),row.get("host_name").toString(),row.get("action_name").toString()),
                "Previously flagged in "+row.get("n")+" saved case(s), latest #"+row.get("latest"));
        }
        Map<String,String> blocked=new HashMap<>();
        for(var row:rows("SELECT ip, reason FROM blocked_ips")) blocked.put((String)row.get("ip"),(String)row.get("reason"));
        Map<Integer,String> notes=new LinkedHashMap<>();
        int position=0;
        for(LogEvent e:item.events) {
            position++;
            List<String> matches=new ArrayList<>();
            String hit=previous.get(List.of(e.user,e.host,e.action));
            if(hit!=null) matches.add(hit);
            if(blocked.containsKey(e.host)) matches.add("Listed IP "+e.host+" · "+blocked.get(e.host));
            if(!matches.isEmpty()){
                String note=String.join(" | ",matches);
                notes.put(position,note);
                e.flag(note);
            }
        }
        item.incidents.addAll(new EventCorrelator().findIncidents(item.events));
        cases.save(db,item);
        update("INSERT INTO case_owners(case_id,user_id) VALUES(?,?)",item.id,owner);
        for(var n:notes.entrySet()) update("INSERT INTO evidence_context VALUES(?,?,?)",item.id,n.getKey(),n.getValue());
        syncAlerts(item.id);
        audit(sample?"Sample created":"Log investigated","#"+item.id+" · "+item.name+" · "+item.events.size()+" events");
        return Map.of("id",item.id,"matched",notes.size());
    }

    void loginEvent(String user,String ip,String action,String detail) throws SQLException {
        var records=rows("SELECT case_id FROM case_owners WHERE user_id=? AND login_case=1",user);
        int id;
        if(records.isEmpty()){
            Investigation item=new Investigation("Test Login System · "+user);
            cases.save(db,item);
            id=item.id;
            update("INSERT INTO case_owners VALUES(?,?,1)",id,user);
        } else id=((Number)records.get(0).get("case_id")).intValue();
        addEvent(id,Map.of("user",user,"action",action,"time",utils.DataTimeUtil.format(LocalDateTime.now()),
                          "host",ip),detail,true);
    }

    private void lockCase(int id) throws SQLException {
        if (rows("SELECT id FROM investigations WHERE id=? FOR UPDATE", id).isEmpty())
            throw new IllegalArgumentException("Investigation no longer exists.");
    }

    void addEvent(int id, Map<String,String> fields, String detail) throws SQLException {
        addEvent(id,fields,detail,false);
    }

    private void addEvent(int id, Map<String,String> fields, String detail, boolean fromLogin) throws SQLException {
        lockCase(id);
        String user = required(fields.get("user"), 255);
        String host = required(fields.get("host"), 255);
        String action = required(fields.get("action"), 255).toUpperCase(Locale.ROOT);
        String time = required(fields.get("time"), 19);
        try { utils.DataTimeUtil.parse(time); }
        catch (java.time.format.DateTimeParseException e) { throw new IllegalArgumentException("Enter a valid date and time."); }
        detail = required(detail, 2000);
        var prior = rows("SELECT MAX(position_no) n FROM log_events WHERE case_id=?", id);
        Number max = (Number) prior.get(0).get("n");
        var sequence = rows("SELECT last_position FROM event_sequence WHERE case_id=?",id);
        int pos = 1 + (sequence.isEmpty() ? (max == null ? 0 : max.intValue()) :
                ((Number)sequence.get(0).get("last_position")).intValue());
        if (sequence.isEmpty()) update("INSERT INTO event_sequence VALUES(?,?)",id,pos);
        else update("UPDATE event_sequence SET last_position=? WHERE case_id=?",pos,id);
        update("""
            INSERT INTO log_events(case_id,position_no,event_time,user_name,host_name,action_name,
                detail,source_file,source_line,finding) VALUES(?,?,?,?,?,?,?,?,?,'')
            """, id,pos,time,user,host,action,detail,fromLogin ? "Test Login System" : "Manual entry",pos);
        var priorCases = rows("""
            SELECT COUNT(DISTINCT case_id) n,MAX(case_id) latest FROM log_events
            WHERE case_id IN (SELECT c.case_id FROM case_owners c JOIN case_owners me ON me.user_id=c.user_id WHERE me.case_id=?) AND case_id<>? AND user_name=? AND host_name=? AND action_name=? AND finding<>''
            """,id,id,user,host,action).get(0);
        List<String> notes = new ArrayList<>();
        if (priorCases.get("latest") != null)
            notes.add("Previously flagged in "+priorCases.get("n")+" saved case(s), latest #"+priorCases.get("latest"));
        for(var row:rows("SELECT reason FROM blocked_ips WHERE ip=?",host))
            notes.add("Listed IP "+host+" · "+row.get("reason"));
        if(!notes.isEmpty()) update("INSERT INTO evidence_context VALUES(?,?,?)",id,pos,String.join(" | ",notes));
        rebuildIncidents(id);
        audit("Event added","#"+id+" · event "+pos);
    }

    private String required(String value,int limit) {
        if(value==null || value.isBlank() || value.strip().length()>limit)
            throw new IllegalArgumentException("Check the event fields and their length.");
        return value.strip();
    }

    void setEventStatus(int id,int pos,String state) throws SQLException {
        lockCase(id);
        if(!rows("SELECT 1 FROM alert_members WHERE case_id=? AND position_no=?",id,pos).isEmpty())
            throw new SecurityException("Use administrator alert review to change the status.");
        if(!Set.of("Open","In review","Reviewed","Resolved").contains(state))
            throw new IllegalArgumentException("Choose a valid status.");
        if(rows("SELECT 1 FROM log_events WHERE case_id=? AND position_no=?",id,pos).isEmpty())
            throw new IllegalArgumentException("Event no longer exists.");
        update("DELETE FROM event_status WHERE case_id=? AND position_no=?",id,pos);
        update("INSERT INTO event_status VALUES(?,?,?)",id,pos,state);
        audit("Event status updated","#"+id+" · event "+pos+" · "+state);
    }

    void deleteEvent(int id,int pos) throws SQLException {
        lockCase(id);
        if (rows("SELECT last_position FROM event_sequence WHERE case_id=?",id).isEmpty())
            update("INSERT INTO event_sequence SELECT case_id,MAX(position_no) FROM log_events WHERE case_id=? GROUP BY case_id",id);
        if(update("DELETE FROM log_events WHERE case_id=? AND position_no=?",id,pos)!=1)
            throw new IllegalArgumentException("Event no longer exists.");
        rebuildIncidents(id);
        audit("Event deleted","#"+id+" · event "+pos);
    }

    private void rebuildIncidents(int id) throws SQLException {
        // Keep event IDs and review records stable while recalculating the case timeline.
        Investigation item=new Investigation("");
        item.id=id;
        Map<LogEvent,Integer> positions=new IdentityHashMap<>();
        for(var row:rows("""
            SELECT e.*, c.note FROM log_events e LEFT JOIN evidence_context c
            ON c.case_id=e.case_id AND c.position_no=e.position_no
            WHERE e.case_id=? ORDER BY e.event_time,e.position_no
            """,id)){
            LogEvent e=new LogEvent(utils.DataTimeUtil.parse((String)row.get("event_time")),
                (String)row.get("user_name"),(String)row.get("host_name"),(String)row.get("action_name"),
                (String)row.get("detail"),(String)row.get("source_file"),((Number)row.get("source_line")).intValue());
            if(row.get("note")!=null) e.flag((String)row.get("note"));
            item.events.add(e);
            positions.put(e,((Number)row.get("position_no")).intValue());
        }
        item.incidents.addAll(new EventCorrelator().findIncidents(item.events));
        update("UPDATE log_events SET incident_no=NULL WHERE case_id=?",id);
        update("DELETE FROM incidents WHERE case_id=?",id);
        new IncidentDAO().save(db,item);
        for(LogEvent e:item.events)
            update("UPDATE log_events SET incident_no=?,finding=? WHERE case_id=? AND position_no=?",
                e.getIncidentNumber()==0?null:e.getIncidentNumber(),e.getFinding(),id,positions.get(e));
        syncAlerts(item.id);
    }

    // Each alert is anchored to a stable evidence row, even if the timeline changes.
    private void syncAlerts(int id) throws SQLException {
        Set<Integer> existing = new HashSet<>();
        for (var row : rows("SELECT position_no FROM security_alerts WHERE case_id=?",id))
            existing.add(((Number)row.get("position_no")).intValue());
        Set<Integer> previousMembers = new HashSet<>();
        for (var member : rows("SELECT position_no FROM alert_members WHERE case_id=?",id))
            previousMembers.add(((Number)member.get("position_no")).intValue());
        update("DELETE FROM alert_members WHERE case_id=?",id);
        Map<List<String>, Integer> anchor = new HashMap<>();
        Map<List<String>, LocalDateTime> last = new HashMap<>();
        Set<Integer> active = new HashSet<>();
        for (var row : rows("""
                SELECT position_no, user_name, host_name, action_name, event_time, finding, source_file
                FROM log_events WHERE case_id=? AND finding<>'' ORDER BY event_time,position_no
                """,id)) {
            String action = (String)row.get("action_name");
            int pos = ((Number)row.get("position_no")).intValue();
            int alert = pos;
            if (action.equals("ACCOUNT_CREATED") && row.get("source_file").equals("Test Login System")) continue;
            if (action.equals("LOGIN_FAILED")) {
                if (!detection.LoginFailureRule.FINDING.equals(row.get("finding"))) continue;
                var key = List.of((String)row.get("user_name"), (String)row.get("host_name"),
                        "Test Login System".equals(row.get("source_file")) ? "live" : "log");
                LocalDateTime at = utils.DataTimeUtil.parse((String)row.get("event_time"));
                if (!last.containsKey(key) || at.isAfter(last.get(key).plusMinutes(5))) anchor.put(key,pos);
                alert = anchor.get(key);
                last.put(key,at);
            }
            if (active.add(alert) && !existing.remove(alert))
                update("INSERT INTO security_alerts(case_id,position_no,state) VALUES(?,?,'Open')",id,alert);
            if (action.equals("LOGIN_FAILED") && !previousMembers.contains(pos)) {
                update("""
                    UPDATE security_alerts SET state='Open',changed_by=NULL,changed_at=NULL
                    WHERE case_id=? AND position_no=? AND state IN ('Resolved','False positive')
                    """,id,alert);
            }
            update("INSERT INTO alert_members VALUES(?,?,?)",id,pos,alert);
        }
        for (int old : existing) update("DELETE FROM security_alerts WHERE case_id=? AND position_no=?",id,old);
    }

    void upgradeAlerts() throws SQLException {
        if (!rows("SELECT version_no FROM alert_migrations WHERE version_no=1").isEmpty()) return;
        db.setAutoCommit(false);
        try {
            for (var row : rows("SELECT case_id FROM case_owners"))
                rebuildIncidents(((Number)row.get("case_id")).intValue());
            update("INSERT INTO alert_migrations VALUES(1)");
            db.commit();
        } catch(SQLException | RuntimeException e) {
            db.rollback();
            throw e;
        } finally {
            db.setAutoCommit(true);
        }
    }

    String report(int id) throws SQLException {
        Investigation item=cases.find(id);
        if(item==null) throw new IllegalArgumentException("Investigation no longer exists.");
        StringBuilder text=new StringBuilder(new ReportGenerator().generate(item));
        for(var n:rows("SELECT position_no,note FROM evidence_context WHERE case_id=? ORDER BY position_no",id))
            text.append("\nEvent ID ").append(n.get("position_no")).append(" · ").append(n.get("note"));
        return text.toString();
    }
}
