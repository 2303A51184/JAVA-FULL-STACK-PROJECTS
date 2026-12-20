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
    static final String DATABASE="placement_db"; static final int PORT=8080;
    static final Set<String> STATUSES=Set.of("APPLIED","SHORTLISTED","INTERVIEW","SELECTED","REJECTED");
    static final String JOB_SELECT="SELECT j.id,c.name AS company,c.location,j.title,j.description,j.min_cgpa,j.max_backlogs,j.branch,j.graduation_year,j.ctc_lpa,j.deadline FROM jobs j JOIN companies c ON c.id=j.company_id";
    static boolean eligible(BigDecimal cgpa,int backlogs,String branch,int year,BigDecimal minimum,int max,String required,int requiredYear,LocalDate deadline) {
        return cgpa.compareTo(minimum)>=0 && backlogs<=max && (required.equalsIgnoreCase("ANY")||required.equalsIgnoreCase(branch)) && year==requiredYear && !deadline.isBefore(LocalDate.now());
    }
    static String branch(Map<String,String> f,String key){return req(f,key,50).toUpperCase(Locale.ROOT);}
    static Object[] profile(Map<String,String> f){
        return new Object[]{req(f,"roll_no",30),branch(f,"branch"),
                decimal(f,"cgpa",BigDecimal.ZERO,BigDecimal.TEN,2),integer(f,"backlogs",0,100),integer(f,"graduation_year",2000,2100)};
    }
    static void initAdmin() throws Exception {
        String adminEmail=env("ADMIN_EMAIL","").trim().toLowerCase(Locale.ROOT), adminPass=env("ADMIN_PASSWORD","");
        if(adminEmail.isEmpty()||adminPass.length()<8||adminPass.length()>128)throw new IllegalArgumentException("Set ADMIN_EMAIL and ADMIN_PASSWORD (8–128 characters).");
        email(Map.of("email",adminEmail));
        try(Connection c=db()){
            change(c,"INSERT INTO users(name,email,password_hash,role) VALUES (?,?,?,'ADMIN')",
                    env("ADMIN_NAME","Placement Administrator"),adminEmail,hash(adminPass));
        }
        System.out.println("Administrator created.");
    }
    static void projectTest(){
        LocalDate future=LocalDate.now().plusDays(2);
        check(eligible(new BigDecimal("9.4"),0,"CSE",2027,new BigDecimal("7.5"),0,"CSE",2027,future),"eligible");
        check(!eligible(new BigDecimal("9.4"),1,"CSE",2027,new BigDecimal("7.5"),0,"ANY",2027,future),"backlog");
        check(!eligible(new BigDecimal("9.4"),0,"CSE",2027,new BigDecimal("7.5"),0,"ECE",2027,future),"branch");
        check(!eligible(new BigDecimal("9.4"),0,"CSE",2027,new BigDecimal("7.5"),0,"ANY",2027,LocalDate.now().minusDays(1)),"deadline");
    }
    static boolean eligibleRow(Map<String,Object> p,Map<String,Object> j){
        return eligible((BigDecimal)p.get("cgpa"),((Number)p.get("backlogs")).intValue(),p.get("branch").toString(),
          ((Number)p.get("graduation_year")).intValue(),(BigDecimal)j.get("min_cgpa"),
          ((Number)j.get("max_backlogs")).intValue(),j.get("branch").toString(),((Number)j.get("graduation_year")).intValue(),
          LocalDate.parse(j.get("deadline").toString()));
    }
    static Map<String,Object> student(Connection c,long id)throws SQLException{
        List<Map<String,Object>> s=rows(c,"SELECT u.name,u.email,s.roll_no,s.branch,s.cgpa,s.backlogs,s.graduation_year FROM students s JOIN users u ON u.id=s.user_id WHERE s.user_id=?",id);
        if(s.isEmpty())throw new Problem(404,"Student profile not found.");return s.get(0);
    }
    static void routes(HttpExchange x,String method,String path)throws Exception{
        if(path.equals("/api/register")&&method.equals("POST")){
            Map<String,String> f=form(x);String name=req(f,"name",100),addr=email(f),pass=password(f);Object[] p=profile(f);
            try(Connection c=db()){
                c.setAutoCommit(false);
                try(PreparedStatement s=c.prepareStatement("INSERT INTO users(name,email,password_hash) VALUES (?,?,?)",Statement.RETURN_GENERATED_KEYS)){
                    s.setString(1,name);s.setString(2,addr);s.setString(3,hash(pass));s.executeUpdate();
                    long id;try(ResultSet r=s.getGeneratedKeys()){if(!r.next())throw new SQLException("Missing user ID");id=r.getLong(1);}
                    change(c,"INSERT INTO students(user_id,roll_no,branch,cgpa,backlogs,graduation_year) VALUES (?,?,?,?,?,?)",
                      id,p[0],p[1],p[2],p[3],p[4]);c.commit();login(x,id,name,"STUDENT");
                }catch(Exception e){c.rollback();throw e;}
            }reply(x,201,obj("ok",true));return;
        }
        if(path.equals("/api/login")&&method.equals("POST")){
            Map<String,String> f=form(x);String addr=email(f),pass=f.getOrDefault("password","");
            try(Connection c=db()){
                List<Map<String,Object>> users=rows(c,"SELECT id,name,role,password_hash FROM users WHERE email=?",addr);
                if(users.isEmpty()||!match(pass,users.get(0).get("password_hash").toString()))throw new Problem(401,"Incorrect email or password.");
                Map<String,Object> u=users.get(0);login(x,((Number)u.get("id")).longValue(),u.get("name").toString(),u.get("role").toString());
            }reply(x,200,obj("ok",true));return;
        }
        Session s=session(x);boolean admin=s.role().equals("ADMIN");
        try(Connection c=db()){
            if(path.equals("/api/profile")&&!admin){
                if(method.equals("GET"))reply(x,200,student(c,s.id()));
                else{Object[] p=profile(form(x));change(c,"UPDATE students SET roll_no=?,branch=?,cgpa=?,backlogs=?,graduation_year=? WHERE user_id=?",p[0],p[1],p[2],p[3],p[4],s.id());reply(x,200,obj("ok",true));}return;
            }
            if(path.equals("/api/jobs")&&method.equals("GET")){
                List<Map<String,Object>> jobs=rows(c,JOB_SELECT+" ORDER BY j.deadline,j.id DESC");
                if(!admin){
                    Map<String,Object> p=student(c,s.id());
                    Set<Long> applied=new HashSet<>();for(Map<String,Object> a:rows(c,"SELECT job_id FROM applications WHERE student_id=?",s.id()))applied.add(((Number)a.get("job_id")).longValue());
                    for(Map<String,Object> j:jobs){j.put("eligible",eligibleRow(p,j));j.put("applied",applied.contains(((Number)j.get("id")).longValue()));}
                }reply(x,200,jobs);return;
            }
            if(path.equals("/api/apply")&&method.equals("POST")&&!admin){
                long id=positive(form(x),"job_id");c.setAutoCommit(false);
                try{
                    List<Map<String,Object>> jobs=rows(c,JOB_SELECT+" WHERE j.id=?",id);
                    if(jobs.isEmpty())throw new Problem(404,"Job not found.");
                    if(!eligibleRow(student(c,s.id()),jobs.get(0)))throw new Problem(403,"You do not meet the eligibility criteria or the deadline has passed.");
                    change(c,"INSERT INTO applications(student_id,job_id) VALUES (?,?)",s.id(),id);c.commit();
                }catch(Exception ex){c.rollback();throw ex;}
                reply(x,201,obj("ok",true));return;
            }
            if(path.equals("/api/applications")&&method.equals("GET")){
                String q="SELECT a.id,a.status,a.applied_at,u.name AS student,s.roll_no,s.cgpa,j.title,c.name AS company FROM applications a JOIN students s ON s.user_id=a.student_id JOIN users u ON u.id=s.user_id JOIN jobs j ON j.id=a.job_id JOIN companies c ON c.id=j.company_id";
                reply(x,200, admin?rows(c,q+" ORDER BY a.applied_at DESC"):rows(c,q+" WHERE a.student_id=? ORDER BY a.applied_at DESC",s.id()));return;
            }
            if(path.startsWith("/api/admin/")&&!admin)throw new Problem(403,"Administrator access required.");
            if(admin&&path.equals("/api/admin/students")&&method.equals("GET")){
                reply(x,200,rows(c,"SELECT u.name,u.email,s.roll_no,s.branch,s.cgpa,s.backlogs,s.graduation_year FROM students s JOIN users u ON u.id=s.user_id ORDER BY u.name"));return;
            }
            if(admin&&path.equals("/api/admin/companies")){
                if(method.equals("GET"))reply(x,200,rows(c,"SELECT id,name,location FROM companies ORDER BY name"));
                else{Map<String,String> f=form(x);long id=Long.parseLong(f.getOrDefault("id","0"));String name=req(f,"name",100),location=req(f,"location",100);
                    if(id==0)change(c,"INSERT INTO companies(name,location) VALUES (?,?)",name,location);
                    else if(change(c,"UPDATE companies SET name=?,location=? WHERE id=?",name,location,id)==0)throw new Problem(404,"Company not found.");
                    reply(x,200,obj("ok",true));}return;
            }
            if(admin&&path.equals("/api/admin/jobs")&&method.equals("POST")){
                Map<String,String> f=form(x);long id;
                try{id=Long.parseLong(f.getOrDefault("id","0"));}catch(Exception e){throw bad("Invalid job id.");}
                Object[] val={positive(f,"company_id"),req(f,"title",120),req(f,"description",1000),decimal(f,"min_cgpa",BigDecimal.ZERO,BigDecimal.TEN,2),integer(f,"max_backlogs",0,100),branch(f,"branch"),integer(f,"graduation_year",2000,2100),decimal(f,"ctc_lpa",BigDecimal.ZERO,new BigDecimal("999"),2),date(f,"deadline").toString()};
                if(id==0)change(c,"INSERT INTO jobs(company_id,title,description,min_cgpa,max_backlogs,branch,graduation_year,ctc_lpa,deadline) VALUES (?,?,?,?,?,?,?,?,?)",val);
                else{Object[] update=Arrays.copyOf(val,10);update[9]=id;if(change(c,"UPDATE jobs SET company_id=?,title=?,description=?,min_cgpa=?,max_backlogs=?,branch=?,graduation_year=?,ctc_lpa=?,deadline=? WHERE id=?",update)==0)throw new Problem(404,"Job not found.");}
                reply(x,200,obj("ok",true));return;
            }
            if(admin&&path.equals("/api/admin/job-detail")&&method.equals("GET")){
                long id=positive(params(x.getRequestURI().getRawQuery()),"id");
                List<Map<String,Object>> j=rows(c,"SELECT * FROM jobs WHERE id=?",id);
                if(j.isEmpty())throw new Problem(404,"Job not found.");reply(x,200,j.get(0));return;
            }
            if(admin&&path.equals("/api/admin/status")&&method.equals("POST")){
                Map<String,String> f=form(x);String status=req(f,"status",30);
                if(!STATUSES.contains(status))throw bad("Invalid application status.");
                if(change(c,"UPDATE applications SET status=? WHERE id=?",status,positive(f,"id"))==0)throw new Problem(404,"Application not found.");
                reply(x,200,obj("ok",true));return;
            }
            throw new Problem(404,"Endpoint not found.");
        }
    }
}
