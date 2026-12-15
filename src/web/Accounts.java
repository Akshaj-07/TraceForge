package web;

import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import com.sun.net.httpserver.HttpExchange;

final class Accounts {
    private record Session(String user, Instant expires) {}
    private final Map<String,Session> sessions=new HashMap<>();
    private final SecureRandom random=new SecureRandom();
    private final Workspace data;
    Accounts(Workspace data){this.data=data;}

    private byte[] derive(String password,byte[] salt) throws GeneralSecurityException {
        PBEKeySpec key=new PBEKeySpec(password.toCharArray(),salt,600000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded();}
        finally{key.clearPassword();}
    }
    void register(String user,String password,String ip) throws Exception {
        if(!user.matches("[A-Za-z0-9_.-]{3,40}")) throw new IllegalArgumentException("Use 3–40 letters, digits, dots, dashes or underscores for the ID.");
        if(password.length()<8 || password.length()>128) throw new IllegalArgumentException("Use a password of 8–128 characters.");
        if(!data.rows("SELECT user_id FROM app_users WHERE user_id=?",user).isEmpty()) throw new IllegalArgumentException("That user ID is already registered.");
        byte[] salt=new byte[16]; random.nextBytes(salt);
        Base64.Encoder encode=Base64.getEncoder();
        data.update("INSERT INTO app_users VALUES(?,?,?)",user,encode.encodeToString(salt),encode.encodeToString(derive(password,salt)));
        data.loginEvent(user,ip,"ACCOUNT_CREATED","Account registered");
    }
    boolean verify(String user,String password,String ip) throws Exception {
        if(user.length()>40 || password.length()>128)return false;
        var rows=data.rows("SELECT salt,password_hash FROM app_users WHERE user_id=? FOR UPDATE",user);
        var decoder=Base64.getDecoder();
        byte[] salt=rows.isEmpty()?new byte[16]:decoder.decode((String)rows.get(0).get("salt"));
        byte[] actual=derive(password,salt);
        if(rows.isEmpty())return false;
        boolean ok=MessageDigest.isEqual(actual,decoder.decode((String)rows.get(0).get("password_hash")));
        data.loginEvent(user,ip,ok?"LOGIN_SUCCESS":"LOGIN_FAILED",ok?"Correct credentials":"Incorrect credentials");
        return ok;
    }
    private String cookie(HttpExchange x){
        for(String part:x.getRequestHeaders().getOrDefault("Cookie",List.of()).stream().flatMap(line->Arrays.stream(line.split(";"))).toList()){
            String value=part.trim();
            if(value.startsWith("tf_session="))return value.substring(11);
        }
        return "";
    }
    String current(HttpExchange x){
        sessions.values().removeIf(s->s.expires().isBefore(Instant.now()));
        Session s=sessions.get(cookie(x));
        return s==null?"":s.user();
    }
    void setSession(HttpExchange x,String user){
        sessions.remove(cookie(x));
        String token="";
        if(!user.isEmpty()){
            byte[] bytes=new byte[32];random.nextBytes(bytes);
            token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            sessions.put(token,new Session(user,Instant.now().plusSeconds(28800)));
        }
        x.getResponseHeaders().add("Set-Cookie","tf_session="+token+"; HttpOnly; SameSite=Strict; Path=/; Max-Age="+(user.isEmpty()?0:28800));
    }
}
