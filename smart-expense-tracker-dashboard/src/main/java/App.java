import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class App {
    static final SecureRandom RNG = new SecureRandom();
    static final Map<String, Session> sessions = new ConcurrentHashMap<>();
    record Session(long id, String name, String role, long expires) {}
    static class Problem extends RuntimeException {
        final int status;
        Problem(int status, String message) { super(message); this.status = status; }
    }
    static Problem bad(String message) { return new Problem(400, message); }
    static String env(String key, String fallback) { return System.getenv().getOrDefault(key, fallback); }
    static Connection db() throws SQLException {
        return DriverManager.getConnection(env("DB_URL", "jdbc:mysql://localhost:3306/" + DATABASE),
                env("DB_USER", "root"), env("DB_PASSWORD", ""));
    }
    static PreparedStatement stmt(Connection c, String sql, Object... values) throws SQLException {
        PreparedStatement s = c.prepareStatement(sql);
        for (int i=0; i<values.length; i++) s.setObject(i+1, values[i]); return s;
    }
    static int change(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement s=stmt(c,sql,values)) { return s.executeUpdate(); }
    }
    static List<Map<String,Object>> rows(Connection c, String sql, Object... values) throws SQLException {
        List<Map<String,Object>> out = new ArrayList<>();
        try (PreparedStatement s=stmt(c,sql,values); ResultSet r=s.executeQuery()) {
            ResultSetMetaData m=r.getMetaData();
            while(r.next()) {
                Map<String,Object> row=new LinkedHashMap<>();
                for(int i=1;i<=m.getColumnCount();i++) row.put(m.getColumnLabel(i),r.getObject(i));
                out.add(row);
            }
        }
        return out;
    }
    static Map<String,Object> obj(Object... v) {
        Map<String,Object> m = new LinkedHashMap<>();
        for(int i=0;i<v.length;i+=2) m.put((String)v[i],v[i+1]); return m;
    }
    static String quote(String text) {
        StringBuilder s = new StringBuilder("\"");
        for(char ch:text.toCharArray()) {
            switch(ch) {
                case '"' -> s.append("\\\""); case '\\' -> s.append("\\\\");
                case '\n' -> s.append("\\n"); case '\r' -> s.append("\\r"); case '\t' -> s.append("\\t");
                default -> { if(ch<32) s.append(String.format("\\u%04x",(int)ch)); else s.append(ch); }
            }
        } return s.append('"').toString();
    }
    static String json(Object value) {
        if(value==null) return "null";
        if(value instanceof Number || value instanceof Boolean) return value.toString();
        if(value instanceof Map<?,?> map) {
            StringJoiner j=new StringJoiner(",","{","}");
            map.forEach((k,v)->j.add(quote(k.toString())+":"+json(v))); return j.toString();
        }
        if(value instanceof Iterable<?> list) {
            StringJoiner j=new StringJoiner(",","[","]"); for(Object v:list) j.add(json(v)); return j.toString();
        }
        return quote(value.toString());
    }
    static void reply(HttpExchange x, int code, Object data) throws IOException {
        send(x,code,"application/json; charset=utf-8",json(data).getBytes(StandardCharsets.UTF_8));
    }
    static void send(HttpExchange x, int code, String contentType, byte[] body) throws IOException {
        x.getResponseHeaders().set("Content-Type",contentType);
        x.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        x.getResponseHeaders().set("Cache-Control","no-store");
        x.getResponseHeaders().set("Content-Security-Policy","default-src 'self'; style-src 'self'; script-src 'self'; form-action 'self'; frame-ancestors 'none'");
        x.sendResponseHeaders(code,body.length);
        try(OutputStream stream=x.getResponseBody()){stream.write(body);}
    }
    static Map<String,String> params(String value) {
        Map<String,String> m=new LinkedHashMap<>();
        if(value==null || value.isBlank()) return m;
        try {
            for(String p:value.split("&")) {
                String[] pair=p.split("=",2);
                m.put(URLDecoder.decode(pair[0],StandardCharsets.UTF_8),URLDecoder.decode(pair.length==2?pair[1]:"",StandardCharsets.UTF_8));
            }
        } catch(IllegalArgumentException ex) { throw bad("Invalid form encoding."); }
        return m;
    }
    static Map<String,String> form(HttpExchange x) throws IOException {
        byte[] b=x.getRequestBody().readNBytes(65537);
        if(b.length>65536) throw new Problem(413,"Form is too large.");
        return params(new String(b,StandardCharsets.UTF_8));
    }
    static String req(Map<String,String> m,String key,int max) {
        String v=m.getOrDefault(key,"").trim();
        if(v.isEmpty()||v.length()>max) throw bad(key+" is required (maximum "+max+" characters)."); return v;
    }
    static String optional(Map<String,String> m,String key,int max) {
        String v=m.getOrDefault(key,"").trim(); if(v.length()>max) throw bad(key+" is too long."); return v;
    }
    static long positive(Map<String,String> m,String key) {
        try { long n=Long.parseLong(req(m,key,18)); if(n<1) throw new Exception(); return n; }
        catch(Exception e){ throw bad("Invalid "+key+"."); }
    }
    static int integer(Map<String,String> m,String key,int min,int max) {
        try {int n=Integer.parseInt(req(m,key,10)); if(n<min||n>max)throw new Exception(); return n;}
        catch(Exception e){throw bad(key+" must be between "+min+" and "+max+".");}
    }
    static BigDecimal decimal(Map<String,String> m,String key,BigDecimal min,BigDecimal max,int scale) {
        try {BigDecimal n=new BigDecimal(req(m,key,24)); if(n.scale()>scale||n.compareTo(min)<0||n.compareTo(max)>0)throw new Exception(); return n;}
        catch(Exception e){throw bad(key+" must be between "+min+" and "+max+" with up to "+scale+" decimal places.");}
    }
    static LocalDate date(Map<String,String> m,String key) {
        try {return LocalDate.parse(req(m,key,10));} catch(Exception e){throw bad("Invalid "+key+" (use YYYY-MM-DD).");}
    }
    static String email(Map<String,String> m) {
        String v=req(m,"email",254).toLowerCase(Locale.ROOT);
        if(!v.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw bad("Enter a valid email address.");
        return v;
    }
    static String password(Map<String,String> m) {
        String v=m.getOrDefault("password","");
        if(v.length()<8||v.length()>128)throw bad("Password must contain 8–128 characters."); return v;
    }
    static byte[] random(int size){byte[] b=new byte[size];RNG.nextBytes(b);return b;}
    static byte[] derive(String pass,byte[] salt) throws Exception {
        PBEKeySpec spec=new PBEKeySpec(pass.toCharArray(),salt,210_000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    static String hash(String pass) throws Exception {
        byte[] salt=random(16); Base64.Encoder b=Base64.getEncoder();
        return b.encodeToString(salt)+":"+b.encodeToString(derive(pass,salt));
    }
    static boolean match(String pass,String saved) throws Exception {
        if(pass.length()>128)return false;
        String[] parts=saved.split(":"); if(parts.length!=2)return false;
        Base64.Decoder d=Base64.getDecoder();
        return MessageDigest.isEqual(derive(pass,d.decode(parts[0])),d.decode(parts[1]));
    }
    static String cookie(HttpExchange x){
        String s=x.getRequestHeaders().getFirst("Cookie"); if(s==null)return "";
        for(String p:s.split(";")){String[] kv=p.trim().split("=",2);if(kv.length==2&&kv[0].equals("session"))return kv[1];}
        return "";
    }
    static void login(HttpExchange x,long id,String name,String role) {
        long now=System.currentTimeMillis(); sessions.entrySet().removeIf(e->e.getValue().expires()<now);
        sessions.remove(cookie(x));
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(random(32));
        sessions.put(token,new Session(id,name,role,now+28800000L));
        x.getResponseHeaders().add("Set-Cookie","session="+token+"; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800");
    }
    static Session session(HttpExchange x) {
        String token=cookie(x); Session s=sessions.get(token);
        if(s==null||s.expires()<System.currentTimeMillis()){sessions.remove(token);throw new Problem(401,"Please sign in.");}
        return s;
    }
    static void logout(HttpExchange x) {
        sessions.remove(cookie(x));
        x.getResponseHeaders().add("Set-Cookie","session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
    }
    static void staticFile(HttpExchange x,String path) throws IOException {
        String file=switch(path){case "/" -> "index.html";case "/style.css" -> "style.css";case "/app.js" -> "app.js";default -> null;};
        if(file==null)throw new Problem(404,"Not found.");
        String type=switch(file){case "style.css" -> "text/css";case "app.js" -> "application/javascript";default -> "text/html";};
        InputStream resource=App.class.getResourceAsStream("/web/"+file);
        if(resource==null) {
            java.nio.file.Path local=java.nio.file.Path.of("src/main/resources/web",file);
            if(java.nio.file.Files.exists(local))resource=java.nio.file.Files.newInputStream(local);
        }
        if(resource==null)throw new Problem(404,"Page not found.");
        try(InputStream in=resource){send(x,200,type+"; charset=utf-8",in.readAllBytes());}
    }
    static void handle(HttpExchange x) throws IOException {
        try {
            String path=x.getRequestURI().getPath(); String method=x.getRequestMethod();
            if(!method.equals("GET")&&!method.equals("POST"))throw new Problem(405,"Method not allowed.");
            if(method.equals("POST")){
                String origin=x.getRequestHeaders().getFirst("Origin"), host=x.getRequestHeaders().getFirst("Host");
                if(origin!=null&&!origin.equals("http://"+host)&&!origin.equals("https://"+host))throw new Problem(403,"Cross-site request blocked.");
            }
            if(!path.startsWith("/api/")){if(!method.equals("GET"))throw new Problem(405,"Method not allowed.");staticFile(x,path);return;}
            if(path.equals("/api/health")&&method.equals("GET")){
                try(Connection c=db()){reply(x,200,obj("status","ok","database",c.isValid(2)));}return;
            }
            if(path.equals("/api/logout")&&method.equals("POST")){logout(x);reply(x,200,obj("ok",true));return;}
            if(path.equals("/api/me")&&method.equals("GET")){
                Session s=session(x);reply(x,200,obj("id",s.id(),"name",s.name(),"role",s.role()));return;
            }
            routes(x,method,path);
        } catch(Problem e){reply(x,e.status,obj("error",e.getMessage()));}
        catch(SQLException e){
            if("23000".equals(e.getSQLState()))reply(x,409,obj("error","That record already exists or is referenced by another record."));
            else {System.err.println("Database operation failed: "+e.getSQLState());reply(x,503,obj("error","Database unavailable. Check the MySQL setup and try again."));}
        } catch(Exception e){e.printStackTrace(System.err);reply(x,500,obj("error","Unexpected server error."));}
        finally{x.close();}
    }
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static void selfTest() throws Exception {
        check(json(obj("name","a\"b\n")).equals("{\"name\":\"a\\\"b\\n\"}"),"json escaping");
        check(params("a=hello+world&b=%2B").get("b").equals("+"),"URL decoding");
        String h=hash("demo-password");check(match("demo-password",h)&&!match("wrong",h),"password hashing");
        check(!hash("demo-password").equals(h),"unique salt");
        check(decimal(Map.of("amount","12.50"),"amount",BigDecimal.ZERO,new BigDecimal("100"),2).toString().equals("12.50"),"currency parsing");
        try{date(Map.of("date","2026-02-30"),"date");throw new AssertionError("date validation");}catch(Problem expected){}
        projectTest();
        System.out.println("All built-in self-tests passed.");
    }
    public static void main(String[] args) throws Exception {
        if(args.length>0&&args[0].equals("--self-test")){selfTest();return;}
        if(args.length>0&&args[0].equals("--init-admin")){initAdmin();return;}
        int port=Integer.parseInt(env("PORT",Integer.toString(PORT)));
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),0);
        server.createContext("/",App::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));server.start();
        System.out.println("App listening at http://localhost:"+port);
    }
    static final String DATABASE="expense_db"; static final int PORT=8081;
    static void initAdmin(){throw bad("This project has no administrator role.");}
    static String type(Map<String,String> f){
        String t=req(f,"type",7).toUpperCase(Locale.ROOT);
        if(!Set.of("INCOME","EXPENSE").contains(t))throw bad("Choose INCOME or EXPENSE.");return t;
    }
    static Object[] txn(Map<String,String> f){
        return new Object[]{type(f),decimal(f,"amount",new BigDecimal("0.01"),new BigDecimal("9999999999.99"),2),req(f,"category",50),date(f,"transaction_date").toString(),optional(f,"note",250)};
    }
    static Map<String,Object> totals(List<Map<String,Object>> items){
        BigDecimal income=BigDecimal.ZERO, expense=BigDecimal.ZERO;
        Map<String,BigDecimal> categories=new TreeMap<>();
        for(Map<String,Object> t:items){
            BigDecimal amount=(BigDecimal)t.get("amount");
            if(t.get("type").equals("INCOME"))income=income.add(amount);
            else{expense=expense.add(amount);categories.merge(t.get("category").toString(),amount,BigDecimal::add);}
        }
        List<Map<String,Object>> breakdown=new ArrayList<>();
        categories.forEach((k,v)->breakdown.add(obj("category",k,"amount",v)));
        breakdown.sort((a,b)->((BigDecimal)b.get("amount")).compareTo((BigDecimal)a.get("amount")));
        return obj("income",income,"expense",expense,"balance",income.subtract(expense),"categories",breakdown);
    }
    static void projectTest(){
        Map<String,Object> t=totals(List.of(obj("type","INCOME","amount",new BigDecimal("100.10"),"category","Salary"),
            obj("type","EXPENSE","amount",new BigDecimal("20.05"),"category","Food"),
            obj("type","EXPENSE","amount",new BigDecimal("10.05"),"category","Food")));
        check(((BigDecimal)t.get("balance")).compareTo(new BigDecimal("70.00"))==0,"balance calculation");
        check(((List<?>)t.get("categories")).size()==1,"category aggregation");
        try{type(Map.of("type","other"));throw new AssertionError("invalid type");}catch(Problem expected){}
    }
    static void routes(HttpExchange x,String method,String path)throws Exception {
        if(path.equals("/api/register")&&method.equals("POST")){
            Map<String,String> f=form(x);String name=req(f,"name",100),addr=email(f),pass=password(f);
            try(Connection c=db();PreparedStatement q=c.prepareStatement("INSERT INTO users(name,email,password_hash) VALUES (?,?,?)",Statement.RETURN_GENERATED_KEYS)){
                q.setString(1,name);q.setString(2,addr);q.setString(3,hash(pass));q.executeUpdate();
                try(ResultSet r=q.getGeneratedKeys()){if(!r.next())throw new SQLException("Missing user id");login(x,r.getLong(1),name,"USER");}
            }
            reply(x,201,obj("ok",true));return;
        }
        if(path.equals("/api/login")&&method.equals("POST")){
            Map<String,String> f=form(x);String addr=email(f),pass=f.getOrDefault("password","");
            try(Connection c=db()){
                List<Map<String,Object>> users=rows(c,"SELECT id,name,password_hash FROM users WHERE email=?",addr);
                if(users.isEmpty()||!match(pass,users.get(0).get("password_hash").toString()))throw new Problem(401,"Incorrect email or password.");
                Map<String,Object> u=users.get(0);login(x,((Number)u.get("id")).longValue(),u.get("name").toString(),"USER");
            }reply(x,200,obj("ok",true));return;
        }
        Session s=session(x);
        try(Connection c=db()){
            if(path.equals("/api/dashboard")&&method.equals("GET")){
                Map<String,String> f=params(x.getRequestURI().getRawQuery());
                StringBuilder q=new StringBuilder("SELECT id,type,amount,category,transaction_date,note FROM transactions WHERE user_id=?");
                List<Object> values=new ArrayList<>();values.add(s.id());
                if(!f.getOrDefault("from","").isBlank()){q.append(" AND transaction_date>=?");values.add(date(f,"from").toString());}
                if(!f.getOrDefault("to","").isBlank()){q.append(" AND transaction_date<=?");values.add(date(f,"to").toString());}
                if(!f.getOrDefault("from","").isBlank()&&!f.getOrDefault("to","").isBlank()&&date(f,"from").isAfter(date(f,"to")))throw bad("Start date must not be after end date.");
                if(!f.getOrDefault("category","").isBlank()){q.append(" AND category=?");values.add(req(f,"category",50));}
                q.append(" ORDER BY transaction_date DESC,id DESC");
                List<Map<String,Object>> txns=rows(c,q.toString(),values.toArray());
                Map<String,Object> result=totals(txns);result.put("transactions",txns);
                result.put("allCategories",rows(c,"SELECT DISTINCT category FROM transactions WHERE user_id=? ORDER BY category",s.id()));
                reply(x,200,result);return;
            }
            if(path.equals("/api/transactions")&&method.equals("POST")){
                Map<String,String> f=form(x);Object[] t=txn(f);
                if(f.getOrDefault("id","").isBlank())change(c,"INSERT INTO transactions(user_id,type,amount,category,transaction_date,note) VALUES (?,?,?,?,?,?)",
                    s.id(),t[0],t[1],t[2],t[3],t[4]);
                else if(change(c,"UPDATE transactions SET type=?,amount=?,category=?,transaction_date=?,note=? WHERE id=? AND user_id=?",t[0],t[1],t[2],t[3],t[4],positive(f,"id"),s.id())==0)throw new Problem(404,"Transaction not found.");
                reply(x,200,obj("ok",true));return;
            }
            if(path.equals("/api/delete")&&method.equals("POST")){
                if(change(c,"DELETE FROM transactions WHERE id=? AND user_id=?",positive(form(x),"id"),s.id())==0)throw new Problem(404,"Transaction not found.");
                reply(x,200,obj("ok",true));return;
            }
            throw new Problem(404,"Endpoint not found.");
        }
    }
}
