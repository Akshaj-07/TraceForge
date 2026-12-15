package web;

import com.sun.net.httpserver.*;
import database.DatabaseConnection;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

public final class Dashboard {
    private final Connection db;
    private final Workspace data;
    private final Accounts accounts;
    private final String token=UUID.randomUUID().toString();
    private final AlertManager alerts;
    private static final Map<String, String> ASSET_TYPES = Map.of(
        "/", "text/html", "/app.js", "text/javascript", "/app.css", "text/css");
    private final Map<String, byte[]> assets;
    private final HttpServer server;
    public Dashboard() throws Exception {
        assets = loadAssets();
        DatabaseConnection.initialize();
        db=DatabaseConnection.open();
        data=new Workspace(db);
        data.upgradeAlerts();
        accounts=new Accounts(data);
        alerts=data.alerts;
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),16);
        server.createContext("/",this::handle);
    }
    private Map<String, byte[]> loadAssets() throws IOException {
        Map<String, byte[]> loaded = new HashMap<>();
        for (String route : ASSET_TYPES.keySet()) {
            String filename = "web" + (route.equals("/") ? "/index.html" : route);
            byte[] bytes;
            try (InputStream bundled = getClass().getResourceAsStream("/" + filename)) {
                if (bundled != null) {
                    bytes = bundled.readAllBytes();
                } else {
                    Path file = Path.of(filename);
                    if (!Files.isRegularFile(file)) {
                        throw new IOException("Dashboard file missing: " + filename
                            + ". Run from the extracted TraceForge folder or use Start-TraceForge.bat.");
                    }
                    bytes = Files.readAllBytes(file);
                }
            }
            if (route.equals("/")) {
                String html = new String(bytes, StandardCharsets.UTF_8);
                bytes = html.replace("__SESSION_KEY__", token).getBytes(StandardCharsets.UTF_8);
            }
            loaded.put(route, bytes);
        }
        return loaded;
    }

    public void printSetup() throws SQLException { alerts.printSetup(); }

    public URI start() {
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(()->{
            server.stop(0);
            try {db.close();} catch(SQLException ignored) {}
        }));
        return URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/");
    }
    private void send(HttpExchange x,int status,String type,byte[] bytes) throws IOException {
        x.getResponseHeaders().set("Content-Type",type+"; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control","no-store");
        x.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        x.getResponseHeaders().set("Content-Security-Policy","default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'");
        x.sendResponseHeaders(status,bytes.length);
        x.getResponseBody().write(bytes);
    }
    private void json(HttpExchange x,int status,Object obj) throws IOException {
        send(x,status,"application/json",Json.encode(obj).getBytes(StandardCharsets.UTF_8));
    }
    private void handle(HttpExchange x) throws IOException {
        try {
            String host="127.0.0.1:"+server.getAddress().getPort();
            if(!host.equals(x.getRequestHeaders().getFirst("Host"))) { json(x,403,"Invalid host");return; }
            String path=x.getRequestURI().getPath();
            if(path.startsWith("/api/")) {
                if(!token.equals(x.getRequestHeaders().getFirst("X-Workspace-Key"))) { json(x,403,"Invalid session");return; }
                String owner=accounts.current(x);
                if(x.getRequestMethod().equals("GET")){
                    if(path.equals("/api/session")) json(x,200,Map.of("user",owner,
                            "admin",alerts.isAdmin(owner),"setup",alerts.needsSetup()));
                    else if(path.equals("/api/alerts") && alerts.isAdmin(owner)) json(x,200,alerts.overview());
                    else if(path.equals("/api/alerts")) json(x,403,"Administrator access required.");
                    else if(owner.isEmpty()) json(x,401,"Sign in through Test Login System first.");
                    else if(path.equals("/api/state")) json(x,200,Map.of("data",data.snapshot(owner)));
                    else json(x,404,"Unknown request");
                    return;
                }
                if(!x.getRequestMethod().equals("POST")) {json(x,405,"Use POST");return;}
                byte[] bytes=x.getRequestBody().readNBytes(1024*1024+1);
                if(bytes.length>1024*1024){json(x,413,"Maximum file size is 1 MiB.");return;}
                Map<String,String> params=new HashMap<>();
                String query=x.getRequestURI().getRawQuery();
                if (query!=null) for(String pair:query.split("&")){
                    String[] kv=pair.split("=",2);
                    if(kv.length==2) params.put(kv[0],URLDecoder.decode(kv[1],StandardCharsets.UTF_8));
                }
                String op=path.substring(5);
                String user=params.getOrDefault("userId","").strip();
                String body=new String(bytes,StandardCharsets.UTF_8);
                if(owner.isEmpty() && !Set.of("register","login").contains(op)){
                    json(x,401,"Sign in through Test Login System first.");return;
                }
                String ip=x.getRemoteAddress().getAddress().getHostAddress();
                if((op.equals("login") || op.equals("register")) && alerts.isBlocked(ip)){
                    json(x,403,"This IP is temporarily blocked. Ask an administrator to unblock it or wait up to 15 minutes.");
                    return;
                }
                Object result;
                db.setAutoCommit(false);
                try{
                    switch(op){
                        case "register" -> { accounts.register(user,body,ip); result=true; }
                        case "login" -> result=accounts.verify(user,body,ip);
                        case "setupAdmin" -> { alerts.claim(owner,body); result=true; }
                        case "block","unblock","alertStatus" -> {
                            alerts.change(owner,op,params,body);
                            result=true;
                        }
                        case "logout" -> result=true;
                        case "lookup" -> {
                            if(!owner.equals(user)) throw new IllegalArgumentException("Enter your signed-in user ID.");
                            result=data.snapshot(owner);
                        }
                        default -> result=action(op,params,body,owner);
                    }
                    db.commit();
                } catch(Exception e){db.rollback();throw e;}
                finally{db.setAutoCommit(true);}
                if(op.equals("login")){
                    if(!Boolean.TRUE.equals(result)){json(x,401,"Incorrect user ID or password.");return;}
                    accounts.setSession(x,user);
                } else if(op.equals("logout")) accounts.setSession(x,"");
                json(x,200,result);
            } else {
                byte[] asset = assets.get(path);
                if (asset == null) {
                    json(x, 404, "Missing resource");
                    return;
                }
                send(x, 200, ASSET_TYPES.get(path), asset);
            }
        } catch(SecurityException e){json(x,403,e.getMessage());}
        catch(IllegalArgumentException e){json(x,400,Objects.toString(e.getMessage(),"Invalid input"));}
        catch(Exception e){e.printStackTrace();json(x,500,"Could not complete the operation. See the launcher for details.");}
        finally{x.close();}
    }
    private Object action(String op,Map<String,String> p,String body,String owner) throws Exception {
        String name=p.getOrDefault("name","upload.log").strip();
        if(name.length()>180||name.isEmpty())throw new IllegalArgumentException("Choose a shorter filename.");
        int id=Integer.parseInt(p.getOrDefault("id","0"));
        if(!Set.of("sample","upload").contains(op) &&
           data.rows("SELECT case_id FROM case_owners WHERE case_id=? AND user_id=?",id,owner).isEmpty())
            throw new IllegalArgumentException("No matching investigation for your ID.");
        switch(op){
            case "sample": case "upload":
                boolean sample = op.equals("sample");
                String title = p.getOrDefault("title", sample ? "Sample investigation" : name).strip();
                if (title.isEmpty() || title.length() > 120) throw new IllegalArgumentException("Enter a case name of 1–120 characters.");
                return data.create(name,body,sample,title,owner);
            case "view": case "report":
                String report=data.report(id);
                data.audit(op.equals("view")?"Case viewed":"Report generated","#"+id);
                return Map.of("report",report);
            case "delete":
                if(data.update("DELETE FROM investigations WHERE id=?",id)!=1)throw new IllegalArgumentException("Investigation no longer exists.");
                data.audit("Case deleted","#"+id);break;
            case "addEvent":
                data.addEvent(id,p,body);break;
            case "eventStatus":
                data.setEventStatus(id,Integer.parseInt(p.get("event")),p.get("state"));break;
            case "deleteEvent":
                data.deleteEvent(id,Integer.parseInt(p.get("event")));break;
            default: throw new IllegalArgumentException("Unknown action.");
        }
        return Map.of("ok",true);
    }
}
