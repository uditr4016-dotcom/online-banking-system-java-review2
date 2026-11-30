package edu.guvi.banking;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;

/** Small end-to-end checks against an isolated local server and fresh sample-data file. */
public final class IntegrationChecks {
    private static final int PORT=18989;
    private static final String BASE="http://127.0.0.1:"+PORT;
    private static int checks;

    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("online-bank-check-");
        Process server=null;
        try{
            String java=Path.of(System.getProperty("java.home"),"bin","java.exe").toString();
            ProcessBuilder pb=new ProcessBuilder(java,"--add-modules","jdk.httpserver","-cp",args[0],"edu.guvi.banking.BankApp");
            pb.redirectErrorStream(true);pb.redirectOutput(temp.resolve("server.log").toFile());
            pb.environment().put("BANK_PORT",String.valueOf(PORT));pb.environment().put("BANK_DATA_FILE",temp.resolve("state.bin").toString());server=pb.start();
            HttpClient probe=client();boolean ready=false;
            for(int i=0;i<50&&!ready;i++){try{ready=get(probe,"/api/me").statusCode()==401;}catch(Exception ignored){Thread.sleep(100);}}
            check(ready,"server starts and requires a sign-in");

            HttpClient admin=client();HttpResponse<String> login=post(admin,"/api/login",Map.of("username","admin","password","Admin123!"));String adminCookie=cookie(login);
            check(login.statusCode()==200&&login.body().contains("ADMIN"),"administrator can sign in");
            HttpResponse<String> adminData=get(admin,"/api/admin/data",adminCookie);check(adminData.statusCode()==200&&adminData.body().contains("Maya Patel"),"administrator sees demo user records");

            HttpClient maya=client();HttpResponse<String> mayaLogin=post(maya,"/api/login",Map.of("username","maya","password","Customer123!"));String mayaCookie=cookie(mayaLogin);check(mayaLogin.statusCode()==200,"customer can sign in");
            String start=get(maya,"/api/customer/data",mayaCookie).body();check(start.contains("48250.00"),"customer sees seeded sample balance");
            check(get(maya,"/api/admin/data",mayaCookie).statusCode()==403,"customer cannot open administrator data");

            HttpResponse<String> transfer=post(maya,"/api/customer/transfer",Map.of("recipient","GU0000052002","amount","50.00"),mayaCookie);
            check(transfer.statusCode()==200&&transfer.body().contains("48200.00"),"valid demo transfer is accepted");
            check(get(maya,"/api/customer/data",mayaCookie).body().contains("48200.00"),"transfer updates the sender balance");
            check(get(admin,"/api/admin/data",adminCookie).body().contains("31550.00"),"transfer updates the recipient balance");
            check(post(maya,"/api/customer/transfer",Map.of("recipient","GU0000052002","amount","50000"),mayaCookie).statusCode()==400,"transfer over the demo limit is rejected");

            String mayaId=idFor(adminData.body(),"maya");
            check(mayaId!=null,"administrator data includes customer ID");
            check(post(admin,"/api/admin/user-status",Map.of("id",mayaId),adminCookie).statusCode()==200,"administrator can pause a customer");
            HttpResponse<String> paused= get(maya,"/api/customer/data",mayaCookie);check(paused.statusCode()==401,"paused customer session is blocked (HTTP "+paused.statusCode()+")");
            check(post(admin,"/api/admin/user-status",Map.of("id",mayaId),adminCookie).statusCode()==200,"administrator can reactivate a customer");
            mayaCookie=cookie(post(maya,"/api/login",Map.of("username","maya","password","Customer123!")));
            String arjunId=idFor(adminData.body(),"arjun");
            check(arjunId!=null,"administrator can identify another demo account");
            check(post(admin,"/api/admin/user",Map.of("id",arjunId,"username","arjun","name","Arjun Rao","email","arjun@demo.local","role","ADMIN"),adminCookie).statusCode()==200,"administrator can change a user's role");
            HttpClient arjun=client();String arjunCookie=cookie(post(arjun,"/api/login",Map.of("username","arjun","password","Customer123!")));
            check(get(arjun,"/api/admin/data",arjunCookie).statusCode()==200,"role update changes the available dashboard");
            check(post(admin,"/api/admin/user",Map.of("id",arjunId,"username","arjun","name","Arjun Rao","email","arjun@demo.local","role","CUSTOMER"),adminCookie).statusCode()==200,"administrator can return the role to customer");

            check(post(maya,"/api/customer/password",Map.of("currentPassword","Customer123!","newPassword","MayaDemoPass2026!"),mayaCookie).statusCode()==200,"customer can update the demo password");
            HttpClient oldPass=client();check(post(oldPass,"/api/login",Map.of("username","maya","password","Customer123!")).statusCode()==401,"previous demo password stops working after update");
            HttpClient mayaAgain=client();String mayaAgainCookie=cookie(post(mayaAgain,"/api/login",Map.of("username","maya","password","MayaDemoPass2026!")));

            check(post(admin,"/api/admin/settings",Map.of("transfersEnabled","false"),adminCookie).statusCode()==200,"administrator can pause transfers");
            check(post(mayaAgain,"/api/customer/transfer",Map.of("recipient","GU0000052002","amount","5"),mayaAgainCookie).statusCode()==403,"paused transfers are blocked");
            check(post(admin,"/api/admin/settings",Map.of("transfersEnabled","true"),adminCookie).statusCode()==200,"administrator can resume transfers");
            System.out.println("PASS: "+checks+" integration checks completed.");
        }finally{
            if(server!=null){server.destroy();if(!server.waitFor(3,java.util.concurrent.TimeUnit.SECONDS))server.destroyForcibly();}
            try(var walk=Files.walk(temp)){walk.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});}
        }
    }
    private static HttpClient client(){return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();}
    private static String cookie(HttpResponse<String> response){return response.headers().firstValue("Set-Cookie").orElseThrow(()->new AssertionError("Login did not return a session cookie")).split(";",2)[0];}
    private static String idFor(String json,String username){int at=json.indexOf("\"username\":\""+username+"\"");if(at<0)return null;int start=json.lastIndexOf('{',at),end=json.indexOf('}',at);if(start<0||end<0)return null;Matcher m=Pattern.compile("\"id\":(\\d+)").matcher(json.substring(start,end));return m.find()?m.group(1):null;}
    private static HttpResponse<String> get(HttpClient c,String p)throws Exception{return get(c,p,null);}
    private static HttpResponse<String> get(HttpClient c,String p,String cookie)throws Exception{HttpRequest.Builder b=HttpRequest.newBuilder(URI.create(BASE+p)).timeout(Duration.ofSeconds(4)).GET();if(cookie!=null)b.header("Cookie",cookie);return c.send(b.build(),HttpResponse.BodyHandlers.ofString());}
    private static HttpResponse<String> post(HttpClient c,String p,Map<String,String> form)throws Exception{return post(c,p,form,null);}
    private static HttpResponse<String> post(HttpClient c,String p,Map<String,String> form,String cookie)throws Exception{StringJoiner body=new StringJoiner("&");form.forEach((k,v)->body.add(URLEncoder.encode(k,StandardCharsets.UTF_8)+"="+URLEncoder.encode(v,StandardCharsets.UTF_8)));HttpRequest.Builder b=HttpRequest.newBuilder(URI.create(BASE+p)).timeout(Duration.ofSeconds(4)).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body.toString()));if(cookie!=null)b.header("Cookie",cookie);return c.send(b.build(),HttpResponse.BodyHandlers.ofString());}
    private static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError("Failed: "+name);System.out.println("PASS: "+name);}
}
