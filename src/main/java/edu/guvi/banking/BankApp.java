package edu.guvi.banking;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.*;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/** Local classroom demo: Java's built-in HTTP server and an on-disk sample-data file. */
public final class BankApp {
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("BANK_PORT", "8080"));
    private static final Path DATA_FILE = Path.of(System.getenv().getOrDefault("BANK_DATA_FILE", ".bank-demo/state.bin"));
    private static final Path WEB_ROOT = Path.of("src", "main", "resources", "web");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Store STORE = Store.load();
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();

    private BankApp() {}

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);
        server.createContext("/", BankApp::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(1)));
        server.start();
        System.out.printf("Online Banking classroom demo: http://127.0.0.1:%d%n", PORT);
        System.out.println("Demo logins: admin / Admin123!   |   maya / Customer123!   |   arjun / Customer123!");
    }

    private static void handle(HttpExchange x) throws IOException {
        x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        x.getResponseHeaders().set("X-Frame-Options", "DENY");
        x.getResponseHeaders().set("Referrer-Policy", "same-origin");
        try {
            String path = x.getRequestURI().getPath();
            String method = x.getRequestMethod();
            if (path.startsWith("/api/")) { api(x, path, method); return; }
            serveFile(x, path);
        } catch (Problem p) {
            json(x, p.status, Map.of("error", p.getMessage()));
        } catch (Exception e) {
            e.printStackTrace(System.err);
            json(x, 500, Map.of("error", "The demo could not complete that request."));
        } finally { x.close(); }
    }

    private static void serveFile(HttpExchange x, String path) throws IOException {
        String name = path.equals("/") ? "index.html" : path.substring(1);
        if (name.contains("..") || name.contains("\\")) throw new Problem(404, "Page not found");
        Path file = WEB_ROOT.resolve(name).normalize();
        if (!file.startsWith(WEB_ROOT) || !Files.isRegularFile(file)) throw new Problem(404, "Page not found");
        String type = name.endsWith(".css") ? "text/css; charset=utf-8" : name.endsWith(".js") ? "text/javascript; charset=utf-8" : "text/html; charset=utf-8";
        byte[] bytes = Files.readAllBytes(file);
        x.getResponseHeaders().set("Content-Type", type);
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(200, bytes.length); x.getResponseBody().write(bytes);
    }

    private static void api(HttpExchange x, String path, String method) throws Exception {
        Map<String,String> body = method.equals("POST") ? form(x) : Map.of();
        if (path.equals("/api/login") && method.equals("POST")) { login(x, body); return; }
        if (path.equals("/api/logout") && method.equals("POST")) { logout(x); return; }
        User user = authenticated(x);
        if (path.equals("/api/me") && method.equals("GET")) { json(x,200,me(user)); return; }
        if (path.equals("/api/customer/data") && method.equals("GET")) { requireRole(user,"CUSTOMER"); customerData(x,user); return; }
        if (path.equals("/api/customer/transfer") && method.equals("POST")) { requireRole(user,"CUSTOMER"); transfer(x,user,body); return; }
        if (path.equals("/api/customer/profile") && method.equals("POST")) { requireRole(user,"CUSTOMER"); profile(x,user,body); return; }
        if (path.equals("/api/customer/password") && method.equals("POST")) { requireRole(user,"CUSTOMER"); changePassword(x,user,body); return; }
        if (path.equals("/api/admin/data") && method.equals("GET")) { requireRole(user,"ADMIN"); adminData(x); return; }
        if (path.equals("/api/admin/user") && method.equals("POST")) { requireRole(user,"ADMIN"); saveUser(x,body); return; }
        if (path.equals("/api/admin/user-status") && method.equals("POST")) { requireRole(user,"ADMIN"); changeUserStatus(x,body); return; }
        if (path.equals("/api/admin/settings") && method.equals("POST")) { requireRole(user,"ADMIN"); settings(x,body); return; }
        throw new Problem(404,"API route not found");
    }

    private static void login(HttpExchange x, Map<String,String> f) throws Exception {
        String username = clean(f.get("username"), 32).toLowerCase(Locale.ROOT);
        String password = f.getOrDefault("password", "");
        User found;
        synchronized (STORE) { found = STORE.users.values().stream().filter(u -> u.username.equals(username)).findFirst().orElse(null); }
        if (found == null || !found.active || !verify(password, found.salt, found.passwordHash)) throw new Problem(401,"Username or password is incorrect.");
        String token = randomToken(); SESSIONS.put(token,new Session(found.id,Instant.now()));
        x.getResponseHeaders().add("Set-Cookie","bank_session="+token+"; Path=/; HttpOnly; SameSite=Strict; Max-Age=1800");
        json(x,200,me(found));
    }

    private static void logout(HttpExchange x) throws IOException {
        String token = cookie(x,"bank_session"); if (token != null) SESSIONS.remove(token);
        x.getResponseHeaders().add("Set-Cookie","bank_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        json(x,200,Map.of("ok",true));
    }

    private static void customerData(HttpExchange x, User u) throws IOException {
        synchronized (STORE) {
            List<Map<String,Object>> tx = STORE.transactions.stream().filter(t -> t.ownerId == u.id).sorted(Comparator.comparing((Txn t)->t.time).reversed()).map(t -> txnJson(t,u.id)).toList();
            json(x,200,Map.of("user",me(u),"account",Map.of("number",u.accountNumber,"type","Savings","balance",u.balance),"transactions",tx,"services",List.of(
                    Map.of("name","Education loan","summary","Explore study funding options","status","Information only"),
                    Map.of("name","Fixed deposit","summary","Learn about fixed-term savings","status","Coming soon"),
                    Map.of("name","Investment basics","summary","Read a beginner guide","status","Learning resource"))));
        }
    }

    private static void transfer(HttpExchange x, User sender, Map<String,String> f) throws Exception {
        String targetNo=clean(f.get("recipient"),20); BigDecimal amount;
        try { amount = new BigDecimal(f.getOrDefault("amount", "")); } catch (NumberFormatException ex) { throw new Problem(400,"Enter a valid amount."); }
        if (amount.scale()>2 || amount.compareTo(new BigDecimal("0.00"))<=0 || amount.compareTo(new BigDecimal("25000"))>0) throw new Problem(400,"Enter an amount from ₹0.01 to ₹25,000 with at most two decimal places.");
        synchronized (STORE) {
            if (!STORE.transfersEnabled) throw new Problem(403,"Transfers are paused by the demo administrator.");
            User receiver=STORE.users.values().stream().filter(u->u.accountNumber.equalsIgnoreCase(targetNo)&&u.role.equals("CUSTOMER")&&u.active).findFirst().orElse(null);
            if (receiver==null) throw new Problem(400,"That recipient account was not found.");
            if (receiver.id==sender.id) throw new Problem(400,"Choose another demo customer account.");
            if (sender.balance.compareTo(amount)<0) throw new Problem(400,"There is not enough demo balance for this transfer.");
            sender.balance=sender.balance.subtract(amount); receiver.balance=receiver.balance.add(amount);
            Instant now=Instant.now(); STORE.transactions.add(new Txn(sender.id,receiver.id,"TRANSFER_OUT",amount,"Transfer to "+receiver.name,now));
            STORE.transactions.add(new Txn(receiver.id,sender.id,"TRANSFER_IN",amount,"Transfer from "+sender.name,now));
            STORE.save();
            json(x,200,Map.of("ok",true,"balance",sender.balance,"message","Demo transfer completed."));
        }
    }

    private static void profile(HttpExchange x, User u, Map<String,String> f) throws IOException {
        String name=clean(f.get("name"),80), email=clean(f.get("email"),120).toLowerCase(Locale.ROOT);
        if(name.length()<2 || !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new Problem(400,"Enter a name and a valid email address.");
        synchronized (STORE) {
            if(STORE.users.values().stream().anyMatch(other->other.id!=u.id&&other.email.equalsIgnoreCase(email))) throw new Problem(409,"That email is already in use.");
            u.name=name; u.email=email; STORE.save(); json(x,200,me(u));
        }
    }

    private static void changePassword(HttpExchange x, User u, Map<String,String> f) throws Exception {
        String oldPassword=f.getOrDefault("currentPassword",""), newPassword=f.getOrDefault("newPassword","");
        if(!verify(oldPassword,u.salt,u.passwordHash))throw new Problem(400,"Current password did not match.");
        if(newPassword.length()<10)throw new Problem(400,"Use at least 10 characters for the new demo password.");
        if(oldPassword.equals(newPassword))throw new Problem(400,"Choose a different password.");
        synchronized(STORE){char[] newSalt=salt();u.salt=new String(newSalt);u.passwordHash=hash(newPassword,newSalt);STORE.save();}
        String current=cookie(x,"bank_session");
        SESSIONS.entrySet().removeIf(entry->entry.getValue().userId==u.id&&!entry.getKey().equals(current));
        json(x,200,Map.of("ok",true,"message","Demo password updated. Other demo sessions were signed out."));
    }

    private static void adminData(HttpExchange x) throws IOException {
        synchronized (STORE) {
            List<Map<String,Object>> users=STORE.users.values().stream().sorted(Comparator.comparingLong(u->u.id)).map(BankApp::userJson).toList();
            List<Map<String,Object>> tx=STORE.transactions.stream().sorted(Comparator.comparing((Txn t)->t.time).reversed()).map(t->txnJson(t,0)).toList();
            BigDecimal total=STORE.users.values().stream().filter(u->u.role.equals("CUSTOMER")&&u.active).map(u->u.balance).reduce(BigDecimal.ZERO,BigDecimal::add);
            json(x,200,Map.of("users",users,"transactions",tx,"metrics",Map.of("customers",STORE.users.values().stream().filter(u->u.role.equals("CUSTOMER")).count(),"activeCustomers",STORE.users.values().stream().filter(u->u.role.equals("CUSTOMER")&&u.active).count(),"transactionCount",STORE.transactions.size(),"demoBalances",total),"transfersEnabled",STORE.transfersEnabled));
        }
    }

    private static void saveUser(HttpExchange x, Map<String,String> f) throws Exception {
        String username=clean(f.get("username"),32).toLowerCase(Locale.ROOT), name=clean(f.get("name"),80), email=clean(f.get("email"),120).toLowerCase(Locale.ROOT), role=f.getOrDefault("role","CUSTOMER").toUpperCase(Locale.ROOT);
        if(!username.matches("[a-z0-9._-]{3,32}")||name.length()<2||!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")||!Set.of("CUSTOMER","ADMIN").contains(role)) throw new Problem(400,"Check the username, name, email, and role.");
        synchronized(STORE) {
            String idText=f.getOrDefault("id","").strip();
            if(!idText.isEmpty()) {
                long id; try{id=Long.parseLong(idText);}catch(NumberFormatException e){throw new Problem(400,"Invalid user ID.");}
                User existing=STORE.users.get(id); if(existing==null||existing.id==1)throw new Problem(404,"User not found or not editable.");
                if(STORE.users.values().stream().anyMatch(u->u.id!=id&&(u.username.equals(username)||u.email.equalsIgnoreCase(email))))throw new Problem(409,"That username or email already exists.");
                if(existing.role.equals("ADMIN")&&!role.equals("ADMIN")&&STORE.users.values().stream().filter(u->u.role.equals("ADMIN")&&u.active&&u.id!=id).count()==0)throw new Problem(400,"Keep at least one active administrator.");
                existing.username=username;existing.name=name;existing.email=email;
                if(!existing.role.equals(role)){
                    if(role.equals("CUSTOMER")&&existing.accountNumber.equals("N/A")){existing.accountNumber="GU"+String.format("%010d",id+51000);existing.balance=BigDecimal.ZERO;}
                    if(role.equals("ADMIN")&&existing.role.equals("CUSTOMER")){existing.accountNumber="N/A";existing.balance=BigDecimal.ZERO;}
                    existing.role=role;
                }
                STORE.save();json(x,200,Map.of("ok",true,"user",userJson(existing)));return;
            }
            String password=f.getOrDefault("password","");
            if(password.length()<10) throw new Problem(400,"Set a temporary password with at least 10 characters.");
            if(STORE.users.values().stream().anyMatch(u->u.username.equals(username)||u.email.equalsIgnoreCase(email))) throw new Problem(409,"That username or email already exists.");
            User u=new User(STORE.nextId++,username,name,email,role,true,role.equals("CUSTOMER")?"GU"+String.format("%010d",STORE.nextId+51000):"N/A",role.equals("CUSTOMER")?new BigDecimal("25000.00"):BigDecimal.ZERO);
            char[] salt=salt(); u.salt=new String(salt); u.passwordHash=hash(password,salt); STORE.users.put(u.id,u); STORE.save(); json(x,201,Map.of("ok",true,"user",userJson(u)));
        }
    }

    private static void changeUserStatus(HttpExchange x, Map<String,String> f) throws IOException {
        long id; try{id=Long.parseLong(f.getOrDefault("id",""));}catch(NumberFormatException e){throw new Problem(400,"Invalid user ID.");}
        synchronized(STORE){User u=STORE.users.get(id);if(u==null||u.role.equals("ADMIN"))throw new Problem(404,"Customer not found.");u.active=!u.active;STORE.save();json(x,200,Map.of("ok",true,"active",u.active));}
    }

    private static void settings(HttpExchange x, Map<String,String> f) throws IOException {
        synchronized(STORE){STORE.transfersEnabled=Boolean.parseBoolean(f.getOrDefault("transfersEnabled","false"));STORE.save();json(x,200,Map.of("ok",true,"transfersEnabled",STORE.transfersEnabled));}
    }

    private static Map<String,Object> me(User u){return Map.of("id",u.id,"username",u.username,"name",u.name,"email",u.email,"role",u.role);}
    private static Map<String,Object> userJson(User u){return Map.of("id",u.id,"username",u.username,"name",u.name,"email",u.email,"role",u.role,"active",u.active,"accountNumber",u.accountNumber,"balance",u.balance);}
    private static Map<String,Object> txnJson(Txn t,long viewer){User other=STORE.users.get(viewer==t.ownerId?t.otherId:t.ownerId);boolean incoming=t.type.equals("TRANSFER_IN")||t.type.equals("DEPOSIT");return Map.of("type",t.type,"amount",t.amount,"description",t.description,"time",t.time.toString(),"other",other==null?"Demo account":other.name,"direction",incoming?"IN":"OUT");}

    private static User authenticated(HttpExchange x) {
        String token=cookie(x,"bank_session"); Session s=token==null?null:SESSIONS.get(token);
        if(s==null||s.created.plus(30,ChronoUnit.MINUTES).isBefore(Instant.now())){if(token!=null)SESSIONS.remove(token);throw new Problem(401,"Please sign in again.");}
        User u=STORE.users.get(s.userId);if(u==null||!u.active){SESSIONS.remove(token);throw new Problem(401,"This demo account is unavailable.");}return u;
    }
    private static void requireRole(User u,String role){if(!u.role.equals(role))throw new Problem(403,"You do not have access to that screen.");}
    private static String cookie(HttpExchange x,String key){String c=x.getRequestHeaders().getFirst("Cookie");if(c==null)return null;for(String part:c.split(";")){String[]kv=part.trim().split("=",2);if(kv.length==2&&kv[0].equals(key))return kv[1];}return null;}
    private static Map<String,String> form(HttpExchange x)throws IOException{String ct=x.getRequestHeaders().getFirst("Content-Type");if(ct==null||!ct.startsWith("application/x-www-form-urlencoded"))throw new Problem(415,"Expected a form submission.");byte[]b=x.getRequestBody().readNBytes(8193);if(b.length>8192)throw new Problem(413,"Form is too large.");Map<String,String>r=new HashMap<>();for(String part:new String(b,StandardCharsets.UTF_8).split("&")){String[]kv=part.split("=",2);r.put(URLDecoder.decode(kv[0],StandardCharsets.UTF_8),kv.length>1?URLDecoder.decode(kv[1],StandardCharsets.UTF_8):"");}return r;}
    private static String clean(String s,int max){if(s==null)return "";s=s.strip();return s.length()>max?s.substring(0,max):s;}
    private static void json(HttpExchange x,int status,Object data)throws IOException{byte[]b=encode(data).getBytes(StandardCharsets.UTF_8);x.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");x.getResponseHeaders().set("Cache-Control","no-store");x.sendResponseHeaders(status,b.length);x.getResponseBody().write(b);}
    private static String encode(Object o){if(o==null)return"null";if(o instanceof String||o instanceof Instant)return"\""+escape(o.toString())+"\"";if(o instanceof Number||o instanceof Boolean)return o.toString();if(o instanceof Map<?,?>m){StringJoiner j=new StringJoiner(",","{","}");m.forEach((k,v)->j.add(encode(k.toString())+":"+encode(v)));return j.toString();}if(o instanceof Collection<?>c){StringJoiner j=new StringJoiner(",","[","]");c.forEach(v->j.add(encode(v)));return j.toString();}return encode(o.toString());}
    private static String escape(String s){return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t");}
    private static void hashInit(User u,String password)throws Exception{char[]s=salt();u.salt=new String(s);u.passwordHash=hash(password,s);}
    private static char[] salt(){byte[]b=new byte[16];RANDOM.nextBytes(b);return Base64.getEncoder().encodeToString(b).toCharArray();}
    private static String hash(String password,char[]salt)throws Exception{PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),Base64.getDecoder().decode(new String(salt)),120000,256);try{return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());}finally{spec.clearPassword();}}
    private static boolean verify(String password,String salt,String expected)throws Exception{return MessageDigest.isEqual(Base64.getDecoder().decode(expected),Base64.getDecoder().decode(hash(password,salt.toCharArray())));}
    private static String randomToken(){byte[]b=new byte[32];RANDOM.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}

    private static final class Problem extends RuntimeException{final int status;Problem(int status,String message){super(message);this.status=status;}}
    private record Session(long userId,Instant created){}
    private static final class User implements Serializable{private static final long serialVersionUID=1L;long id;String username,name,email,role;boolean active;String accountNumber;BigDecimal balance;String salt,passwordHash;User(long id,String username,String name,String email,String role,boolean active,String accountNumber,BigDecimal balance){this.id=id;this.username=username;this.name=name;this.email=email;this.role=role;this.active=active;this.accountNumber=accountNumber;this.balance=balance;}}
    private static final class Txn implements Serializable{private static final long serialVersionUID=1L;long ownerId,otherId;String type,description;BigDecimal amount;Instant time;Txn(long ownerId,long otherId,String type,BigDecimal amount,String description,Instant time){this.ownerId=ownerId;this.otherId=otherId;this.type=type;this.amount=amount;this.description=description;this.time=time;}}
    private static final class Store implements Serializable{
        private static final long serialVersionUID=1L;long nextId=1;boolean transfersEnabled=true;LinkedHashMap<Long,User>users=new LinkedHashMap<>();ArrayList<Txn>transactions=new ArrayList<>();
        static Store load(){try{if(Files.exists(DATA_FILE)){try(ObjectInputStream in=new ObjectInputStream(Files.newInputStream(DATA_FILE))){return(Store)in.readObject();}}}catch(Exception e){System.err.println("Could not read local sample data; starting with fresh sample accounts.");}Store s=new Store();try{s.seed();s.save();}catch(Exception e){throw new IllegalStateException("Could not create demo data",e);}return s;}
        void seed()throws Exception{User admin=new User(nextId++,"admin","Demo Administrator","admin@demo.local","ADMIN",true,"N/A",BigDecimal.ZERO);hashInit(admin,"Admin123!");users.put(admin.id,admin);User maya=new User(nextId++,"maya","Maya Patel","maya@demo.local","CUSTOMER",true,"GU0000052001",new BigDecimal("48250.00"));hashInit(maya,"Customer123!");users.put(maya.id,maya);User arjun=new User(nextId++,"arjun","Arjun Rao","arjun@demo.local","CUSTOMER",true,"GU0000052002",new BigDecimal("31500.00"));hashInit(arjun,"Customer123!");users.put(arjun.id,arjun);Instant now=Instant.now();transactions.add(new Txn(maya.id,arjun.id,"TRANSFER_IN",new BigDecimal("4200.00"),"Demo transfer from Arjun",now.minus(3,ChronoUnit.HOURS)));transactions.add(new Txn(maya.id,0,"DEPOSIT",new BigDecimal("12000.00"),"Demo salary credit",now.minus(1,ChronoUnit.DAYS)));transactions.add(new Txn(arjun.id,maya.id,"TRANSFER_OUT",new BigDecimal("4200.00"),"Demo transfer to Maya",now.minus(3,ChronoUnit.HOURS)));transactions.add(new Txn(arjun.id,0,"WITHDRAWAL",new BigDecimal("850.00"),"Demo grocery purchase",now.minus(2,ChronoUnit.DAYS)));}
        synchronized void save()throws IOException{Files.createDirectories(DATA_FILE.getParent());Path tmp=DATA_FILE.resolveSibling("state.tmp");try(ObjectOutputStream out=new ObjectOutputStream(Files.newOutputStream(tmp,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING))){out.writeObject(this);}try{Files.move(tmp,DATA_FILE,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,DATA_FILE,StandardCopyOption.REPLACE_EXISTING);}}
    }
}
