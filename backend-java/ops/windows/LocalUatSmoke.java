import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import javax.net.ssl.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import java.io.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** Operator-only HTTP smoke against the installed JAR. Fictional UAT database only.
 * Passwords and state stay in the installation's private config directory.
 * Uses an explicit CA trust anchor AND normal HTTPS hostname verification, never trust-all.
 */
class LocalUatSmoke {
    static Path root;static String base;static SSLContext tls;static Connection db;
    static Properties state=new Properties();static Path stateFile;
    record Page(int status,String path,String body,byte[] bytes,HttpHeaders headers){}
    static class Browser {
        final HttpClient client=HttpClient.newBuilder().sslContext(tls).cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
        Page send(String path,byte[] body,String type)throws Exception{
            var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(40));
            if(body!=null)b.header("Content-Type",type).POST(HttpRequest.BodyPublishers.ofByteArray(body));
            var r=client.send(b.build(),HttpResponse.BodyHandlers.ofByteArray());
            return new Page(r.statusCode(),r.uri().getPath(),new String(r.body(),StandardCharsets.UTF_8),r.body(),r.headers());
        }
        Page get(String path)throws Exception{return send(path,null,null);}
        Page post(String path,Page form,Map<String,String> values)throws Exception{
            var data=new LinkedHashMap<>(values);data.put("_csrf",field(form,"_csrf"));var parts=new ArrayList<String>();
            data.forEach((k,v)->parts.add(enc(k)+"="+enc(v)));return send(path,String.join("&",parts).getBytes(StandardCharsets.UTF_8),"application/x-www-form-urlencoded");
        }
        Page save(String path,Map<String,String> values)throws Exception{return ok(post(path,get(path),values),path);}
        Page multipart(String path,Page form,Map<String,String> values,String field,String filename,byte[] bytes)throws Exception{
            String boundary="Uat"+UUID.randomUUID().toString().replace("-","");var out=new ByteArrayOutputStream();var data=new LinkedHashMap<>(values);data.put("_csrf",LocalUatSmoke.field(form,"_csrf"));
            for(var e:data.entrySet())out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+e.getKey()+"\"\r\n\r\n"+e.getValue()+"\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+field+"\"; filename=\""+filename+"\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));out.write(bytes);out.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
            return send(path,out.toByteArray(),"multipart/form-data; boundary="+boundary);
        }
        Page login(String user,String password)throws Exception{return ok(post("/login",get("/login"),Map.of("username",user,"password",password)),"login");}
    }
    static String enc(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8);}
    static String match(String input,String regex){var m=Pattern.compile(regex,Pattern.DOTALL).matcher(input);if(!m.find())throw new IllegalStateException("Required smoke form/metadata field absent");return m.group(1);}
    static String field(Page page,String name){String tag=match(page.body(),"(<input\\b[^>]*\\bname=\""+Pattern.quote(name)+"\"[^>]*>)");return match(tag,"\\bvalue=\"([^\"]*)\"");}
    static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
    static Page ok(Page p,String operation){require(p.status()==200,operation+" returned HTTP "+p.status());return p;}
    static Map<String,String> map(String... kv){var m=new LinkedHashMap<String,String>();for(int i=0;i<kv.length;i+=2)m.put(kv[i],kv[i+1]);return m;}
    static String scalar(String sql,String... args)throws Exception{try(var q=db.prepareStatement(sql)){for(int i=0;i<args.length;i++)q.setString(i+1,args[i]);try(var r=q.executeQuery()){return r.next()?r.getString(1):null;}}}
    static String secret(){byte[] b=new byte[24];new SecureRandom().nextBytes(b);return HexFormat.of().formatHex(b)+"aA9!";}
    static void saveState()throws Exception{try(var out=Files.newOutputStream(stateFile)){state.store(out,"PRIVATE fictional UAT credentials/state; do not copy to bug reports or source control");}}
    static byte[] fictionalImage()throws Exception{var image=new BufferedImage(600,200,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,600,200);g.setColor(Color.BLACK);g.drawString("FICTIONAL UAT ONLY",40,35);g.drawLine(40,60,250,140);g.drawLine(250,140,470,70);g.dispose();var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();}
    static String version(String id)throws Exception{return scalar("SELECT version::text FROM hrmis.leave_applications WHERE id=?::uuid",id);}
    static Browser role(Browser admin,String label,String code,String employee)throws Exception{
        String username="uat."+label+"."+state.getProperty("run");String temporary=secret(),password=secret();
        state.setProperty(label+".username",username);state.setProperty(label+".password",password);state.setProperty(label+".temporary",temporary);saveState();
        var fields=map("username",username,"roles",code,"temporaryPassword",temporary,"confirmPassword",temporary,"operatorPassword",state.getProperty("admin.password"));if(employee!=null)fields.put("employeeId",employee);
        admin.save("/accounts/new",fields);var b=new Browser();var page=b.login(username,temporary);require(page.path().equals("/account/password"),"New account must require password change");
        ok(b.post("/account/password",page,map("currentPassword",temporary,"newPassword",password,"confirmPassword",password)),"forced password change");require(b.login(username,password).path().equals("/"),"Changed credential login failed");state.remove(label+".temporary");saveState();return b;
    }
    static void persistedCheck()throws Exception{
        String id=state.getProperty("applicationId");require(id!=null,"No completed local smoke application recorded");
        var employee=new Browser();employee.login(state.getProperty("employee.username"),state.getProperty("employee.password"));var pdf=ok(employee.get("/my/leave/"+id+"/form6/download"),"stored Form 6 retrieval");
        require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pdf.bytes())).equals(state.getProperty("pdfSha256")),"Persisted PDF hash differs");
        require("1".equals(scalar("SELECT count(*)::text FROM hrmis.leave_hr_certifications WHERE application_id=?::uuid",id)),"Certification count changed");
        require("1".equals(scalar("SELECT count(*)::text FROM hrmis.leave_transactions t JOIN hrmis.leave_hr_certifications h ON h.transaction_id=t.id WHERE h.application_id=?::uuid AND t.transaction_type='DEDUCTION' AND t.amount=h.certified_charge",id)),"Exactly-one deduction failed");
        System.out.println("PASS: persisted application, exactly one deduction and identical stored Form 6; application="+id);
    }
    public static void main(String[] args)throws Exception{
        root=Path.of(args.length==0?"C:\\HRMIS":args[0]).toAbsolutePath().normalize();require(root.toString().equalsIgnoreCase("C:\\HRMIS"),"Dedicated UAT installation only");
        String deployment=Files.readString(root.resolve("deployment.json"));require(deployment.contains("LOCAL_UAT_NOT_OFFICIAL"),"Fictional UAT marker required");base="https://"+match(deployment,"\"lanAddress\"\\s*:\\s*\"([^\"]+)\"");
        var certs=CertificateFactory.getInstance("X.509");java.security.cert.Certificate ca;try(var input=Files.newInputStream(root.resolve("data/caddy/pki/authorities/local/root.crt"))){ca=certs.generateCertificate(input);}
        var trust=KeyStore.getInstance(KeyStore.getDefaultType());trust.load(null);trust.setCertificateEntry("approved-uat-ca",ca);var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(trust);tls=SSLContext.getInstance("TLS");tls.init(null,tm.getTrustManagers(),null);
        var config=new Properties();try(var input=Files.newInputStream(root.resolve("config/runtime.properties"))){config.load(input);}
        require("jdbc:postgresql://127.0.0.1:5432/hrmis_uat".equals(config.getProperty("DB_URL")),"Only installed fictional UAT database is allowed");
        db=DriverManager.getConnection(config.getProperty("DB_URL"),config.getProperty("DB_USERNAME"),config.getProperty("DB_PASSWORD"));
        try(Connection connection=db){
            stateFile=root.resolve("config/uat-smoke.properties");if(Files.exists(stateFile))try(var input=Files.newInputStream(stateFile)){state.load(input);}
            var anonymous=new Browser();var login=ok(anonymous.get("/login"),"HTTPS login");
            for(String header:List.of("strict-transport-security","content-security-policy","x-frame-options"))require(login.headers().firstValue(header).isPresent(),"Missing security header: "+header);
            require(login.headers().allValues("set-cookie").stream().anyMatch(c->c.contains("JSESSIONID")&&c.contains("Secure")&&c.contains("HttpOnly")&&c.contains("SameSite=Lax")),"Cookie security flags absent");
            for(String path:List.of("liveness","readiness"))require(ok(anonymous.get("/actuator/health/"+path),"health").body().equals("{\"status\":\"UP\"}"),"Health must expose status only");
            require(anonymous.get("/employees").path().equals("/login"),"Unauthenticated employee access not blocked");
            require("20".equals(scalar("SELECT version FROM hrmis.flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")),"Schema V20 required");
            System.out.println("PASS: CA-validated HTTPS, login, secure cookies/security headers, safe health, anonymous restrictions and schema V20");
            if(args.length>1&&args[1].equals("--read-only")){persistedCheck();return;}
            require(state.getProperty("applicationId")==null,"Smoke already completed; use --read-only, do not recreate transactions");
            state.setProperty("run",UUID.randomUUID().toString().substring(0,8));String tag=state.getProperty("run");
            String credentials=Files.readString(root.resolve("config/uat-accounts.json"));state.setProperty("admin.password",match(credentials,"\"password\"\\s*:\\s*\"([^\"]+)\""));saveState();
            var admin=new Browser();admin.login("uat.admin",state.getProperty("admin.password"));
            admin.save("/admin/departments/new",map("code","UAT-"+tag,"name","Fictional UAT Office "+tag,"active","true"));String dept=scalar("SELECT id::text FROM hrmis.departments WHERE code=?","UAT-"+tag);
            admin.save("/admin/positions/new",map("title","Fictional UAT Position "+tag,"active","true"));String position=scalar("SELECT id::text FROM hrmis.positions WHERE title=?","Fictional UAT Position "+tag);
            admin.save("/employees/new",map("employeeNo","UAT-"+tag,"firstName","Fictional","lastName","Tester","departmentId",dept,"positionId",position,"salary","30000.00","active","true"));String emp=scalar("SELECT id::text FROM hrmis.employees WHERE employee_no=?","UAT-"+tag);
            var hr=role(admin,"hr","HR",null);var head=role(admin,"head","DEPARTMENT_HEAD",null);var mayor=role(admin,"mayor","MAYOR",null);var employee=role(admin,"employee","EMPLOYEE",emp);
            var today=LocalDate.now(ZoneId.of("Asia/Manila"));var day=today.plusDays(7);while(day.getDayOfWeek().getValue()>5)day=day.plusDays(1);String start=today.minusDays(1).toString();
            for(var entry:Map.of("head","DEPARTMENT_HEAD","mayor","MAYOR","hr","HR_CERTIFIER").entrySet()){
                String uid=scalar("SELECT id::text FROM hrmis.user_accounts WHERE username=?",state.getProperty(entry.getKey()+".username"));
                admin.save("/admin/signing-authorities/new",map("authorityType",entry.getValue(),"userId",uid,"departmentId",dept,"effectiveFrom",start,"active","true"));
                ok(hr.post("/hr-form6-configuration/authority",hr.get("/hr-form6-configuration"),map("account",uid,"name","Fictional UAT "+entry.getKey(),"title","Fictional "+entry.getValue(),"reference","FICTIONAL UAT ONLY","verified","true")),"authority printed identity");
            }
            ok(hr.post("/hr-form6-configuration/agency",hr.get("/hr-form6-configuration"),map("name","FICTIONAL LGU UAT - NOT OFFICIAL","reference","FICTIONAL UAT ONLY","verified","true")),"agency identity");
            var schedule=map("code","UAT-"+tag,"name","Fictional UAT schedule","kind","STANDARD_OR_FLEXIBLE","approvalReference","FICTIONAL UAT ONLY","active","true");
            for(int i=0;i<7;i++){schedule.put("days["+i+"].dayOfWeek",Integer.toString(i+1));schedule.put("days["+i+"].workingMinutes",i<5?"480":"0");}
            hr.save("/work-schedules/new",schedule);String sid=scalar("SELECT id::text FROM hrmis.work_schedules WHERE code=?","UAT-"+tag);
            hr.save("/schedule-assignments/new",map("employeeId",emp,"scheduleId",sid,"effectiveFrom",start,"active","true"));
            for(String code:List.of("VL","SL")){
                if(scalar("SELECT id::text FROM hrmis.leave_types WHERE code=?",code)==null)admin.save("/admin/leave-types/new",map("code",code,"name",code.equals("VL")?"Vacation Leave":"Sick Leave","active","true","creditBased","true"));
                hr.save("/leave-credits/opening",map("employeeId",emp,"leaveTypeId",scalar("SELECT id::text FROM hrmis.leave_types WHERE code=?",code),"amount","15.250","effectiveDate",start,"source","FICTIONAL_UAT","reference",tag+code,"verified","true"));
            }
            ok(hr.post("/leave-intake-readiness",hr.get("/leave-intake-readiness"),map("employeeId",emp,"start",start,"end",day.plusDays(30).toString(),"reference","FICTIONAL eligibility and calendar verification","confirmed","true")),"intake verification");
            System.out.println("PASS: role provisioning, forced changes, fictional master data/routes, both opening balances and verified readiness");
            var draft=map("leaveTypeId",scalar("SELECT id::text FROM hrmis.leave_types WHERE code='VL'"),"startDate",day.toString(),"endDate",day.toString(),"detailKind","WITHIN_PHILIPPINES","location","Fictional UAT destination","commutation","NOT_REQUESTED");
            var page=employee.save("/my/leave/new",draft);String id=match(page.path(),"/my/leave/([a-f0-9-]+)");String own="/my/leave/"+id;
            draft.put("version",version(id));draft.put("remarks","FICTIONAL UAT - do not promote to official records");employee.save(own+"/edit",draft);
            require(employee.get("/hr-certification/leave").status()==403,"Employee HR access must be forbidden");
            byte[] image=fictionalImage();var docs=employee.get(own+"/documents");ok(employee.multipart(own+"/documents",docs,map("requestId",UUID.randomUUID().toString(),"version",version(id),"category","OTHER_REQUIRED_SUPPORT"),"file","fictional-support.png",image),"support upload");
            String doc=scalar("SELECT id::text FROM hrmis.leave_supporting_documents WHERE application_id=?::uuid",id);require(Arrays.equals(employee.get(own+"/documents/"+doc).bytes(),image),"Private supporting download differs");
            var sign=ok(employee.post(own+"/sign",employee.get(own),map("version",version(id))),"applicant review");ok(employee.multipart(own+"/submit",sign,map("challenge",field(sign,"challenge"),"currentPassword",state.getProperty("employee.password")),"signature","fictional-signature.png",image),"applicant signature");
            String route="/department-head/leave/"+id;sign=ok(head.post(route+"/sign",head.get(route),map("version",version(id),"decision","FOR_APPROVAL","remarks","Fictional UAT recommendation")),"Head review");ok(head.multipart(route+"/commit",sign,map("challenge",field(sign,"challenge"),"currentPassword",state.getProperty("head.password")),"signature","fictional-signature.png",image),"Head signature");
            route="/approving-authority/leave/"+id;sign=ok(mayor.post(route+"/sign",mayor.get(route),map("version",version(id),"decision","APPROVE")),"authority review");ok(mayor.multipart(route+"/commit",sign,map("challenge",field(sign,"challenge"),"currentPassword",state.getProperty("mayor.password")),"signature","fictional-signature.png",image),"authority signature");
            route="/hr-certification/leave/"+id;require(hr.post(route+"/sign",hr.get(route),map("version",version(id))).status()==400,"Pending document must block HR signing");
            ok(hr.post(route+"/documents/"+doc+"/review",hr.get(route+"/documents"),map("decision","ACCEPTED","remarks","FICTIONAL UAT evidence reviewed")),"document review");
            sign=ok(hr.post(route+"/sign",hr.get(route),map("version",version(id))),"HR review");var finalFields=map("challenge",field(sign,"challenge"),"currentPassword",state.getProperty("hr.password"));ok(hr.multipart(route+"/finalize",sign,finalFields,"signature","fictional-signature.png",image),"HR finalization");require(hr.multipart(route+"/finalize",sign,finalFields,"signature","fictional-signature.png",image).status()!=200,"Duplicate finalization should conflict");
            ok(employee.post(own+"/form6",employee.get(own+"/form6"),Map.of()),"Form 6 generation");var pdf=ok(employee.get(own+"/form6/download"),"Form 6 download");require(Arrays.equals(pdf.bytes(),employee.get(own+"/form6/download").bytes()),"Repeated PDF retrieval differs");
            state.setProperty("applicationId",id);state.setProperty("pdfSha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pdf.bytes())));saveState();
            require(!scalar("SELECT count(*)::text FROM hrmis.leave_application_events WHERE application_id=?::uuid",id).equals("0"),"Workflow history absent");require(!scalar("SELECT count(*)::text FROM hrmis.audit_logs WHERE entity_id=?::uuid",id).equals("0"),"Audit evidence absent");
            var requested=new LinkedHashMap<>(draft);requested.remove("version");var nextDay=day.plusDays(1);while(nextDay.getDayOfWeek().getValue()>5)nextDay=nextDay.plusDays(1);requested.put("startDate",nextDay.toString());requested.put("endDate",nextDay.toString());requested.put("commutation","REQUESTED");page=employee.save("/my/leave/new",requested);String bid=match(page.path(),"/my/leave/([a-f0-9-]+)");require(employee.post("/my/leave/"+bid+"/sign",page,map("version",version(bid))).status()==200,"Requested commutation signing must be reachable");
            ok(employee.post("/logout",employee.get("/"),Map.of()),"logout");require(employee.get("/my/leave").path().equals("/login"),"Logout did not remove authorization");
            persistedCheck();System.out.println("PASS: deployed HTTPS draft/edit/preview/sign/submit, Head/Mayor/HR workflow, upload/download/review, finalization, immutable Form 6, history/audit, commutation signing and logout");
        }
    }
}
