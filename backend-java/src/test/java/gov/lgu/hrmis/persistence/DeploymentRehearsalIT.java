package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.HrmisApplication;
import gov.lgu.hrmis.leave.application.*;
import java.nio.file.*;
import java.net.URI;
import java.net.http.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.*;
import static org.assertj.core.api.Assertions.*;

/** Actual role logins, application workflow, pg_dump/restore and startup. Disposable DBs only. */
class DeploymentRehearsalIT {
    @TempDir Path temp;
    String adminUrl=System.getenv("TEST_DATABASE_URL"),adminUser=System.getenv("TEST_DATABASE_USERNAME"),adminPassword=System.getenv("TEST_DATABASE_PASSWORD");
    String suffix=UUID.randomUUID().toString().replace("-","");
    String source="hrmis_deploy_"+suffix, replacement="hrmis_restore_"+suffix;
    String release="release_"+suffix,runtime="runtime_"+suffix;
    String releasePassword=UUID.randomUUID().toString(),runtimePassword=UUID.randomUUID().toString();
    String pgBin=System.getenv("TEST_PG_BIN");Path passfile;
    String url(String database){return adminUrl.substring(0,adminUrl.lastIndexOf('/')+1)+database;}
    void admin(String sql)throws Exception{try(var c=DriverManager.getConnection(adminUrl,adminUser,adminPassword);var s=c.createStatement()){s.execute(sql);}}
    void sql(String database,String user,String password,String text)throws Exception{try(var c=DriverManager.getConnection(url(database),user,password);var s=c.createStatement()){s.execute(text);}}
    void command(List<String> args,String database,String user)throws Exception{
        var p=new ProcessBuilder(args);var env=p.environment();var uri=URI.create(adminUrl.substring(5));
        env.put("PGHOST",uri.getHost());env.put("PGPORT",Integer.toString(uri.getPort()));env.put("PGDATABASE",database);env.put("PGUSER",user);env.put("PGPASSFILE",passfile.toString());env.remove("PGPASSWORD");
        var output=temp.resolve("command-"+UUID.randomUUID()+".log");p.redirectErrorStream(true).redirectOutput(output.toFile());
        long started=System.nanoTime();var process=p.start();assertThat(process.waitFor(90,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        if(process.exitValue()!=0)Files.copy(output,Path.of("target/deployment-command-failure.log"),StandardCopyOption.REPLACE_EXISTING);
        assertThat(process.exitValue()).withFailMessage("Operational command failed; inspect %s",output).isZero();
        if(args.stream().anyMatch(a->a.endsWith("Backup.ps1")||a.endsWith("Restore.ps1")))
            System.out.println("Operational "+args.stream().filter(a->a.endsWith(".ps1")).findFirst().orElseThrow()+" completed in "+((System.nanoTime()-started)/1_000_000)+" ms");
    }
    String pg(String command){return Path.of(pgBin,command+(System.getProperty("os.name").startsWith("Windows")?".exe":"")).toString();}
    void grants(String database)throws Exception{
        String script=Files.readString(Path.of("ops/database/runtime-grants.sql")).replace("hrmis_runtime",runtime).replace("\\set ON_ERROR_STOP on","");
        sql(database,release,releasePassword,script);
    }
    ConfigurableApplicationContext boot(String database,boolean migrate){
        var e=new StandardEnvironment();var p=new HashMap<String,Object>();
        p.put("DB_URL",url(database));p.put("HRMIS_DB_SCHEMA","hrmis");p.put("debug","false");p.put("trace","false");p.put("server.port","0");
        p.put(migrate?"MIGRATION_DB_USERNAME":"DB_USERNAME",migrate?release:runtime);
        p.put(migrate?"MIGRATION_DB_PASSWORD":"DB_PASSWORD",migrate?releasePassword:runtimePassword);
        e.getPropertySources().addFirst(new MapPropertySource("isolated-deployment-test",p));
        return new SpringApplicationBuilder(HrmisApplication.class,SignedWorkflowIntegrationSupport.TestTime.class)
            .environment(e).profiles(migrate?"prod-release":"prod").run();
    }
    @Test void releaseRuntimeAndRestorePreserveSignedEvidence()throws Exception{
        assertThat(adminUrl).as("Explicit test PostgreSQL required").startsWith("jdbc:postgresql://");assertThat(pgBin).isNotBlank();
        passfile=temp.resolve("pgpass");Files.writeString(passfile,"*:*:*:"+adminUser+":"+adminPassword.replace("\\","\\\\").replace(":","\\:")+"\n*:*:*:"+release+":"+releasePassword+"\n*:*:*:"+runtime+":"+runtimePassword+"\n");
        if(!System.getProperty("os.name").startsWith("Windows"))Files.setPosixFilePermissions(passfile,java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        admin("CREATE DATABASE "+source);admin("CREATE DATABASE "+replacement);
        try {
            var provision=temp.resolve("provision.sql");Files.writeString(provision,Files.readString(Path.of("ops/database/provision.sql")).replace("hrmis_release",release).replace("hrmis_runtime",runtime));
            command(List.of(pg("psql"),"-X","--no-password","-f",provision.toString()),source,adminUser);
            admin("ALTER ROLE "+release+" PASSWORD '"+releasePassword+"'");admin("ALTER ROLE "+runtime+" PASSWORD '"+runtimePassword+"'");
            try(var released=boot(source,true)){assertThat(released.isActive()).isFalse();}
            grants(source);
            UUID id;String hash;
            try(var ctx=boot(source,false)){
                var f=new SignedWorkflowIntegrationSupport(){};ctx.getAutowireCapableBeanFactory().autowireBean(f);f.fixtures();f.signedWorkflowFixtures();
                var form=new ApplicationForm();form.setLeaveTypeId(f.types.findByCode("VL").orElseThrow().getId());form.setStartDate(f.DAY);form.setEndDate(f.DAY);form.setDetailKind(DetailKind.WITHIN_PHILIPPINES);form.setLocation("Fictional staging fixture");form.setCommutation(Commutation.NOT_REQUESTED);
                id=f.as(f.applicant,()->f.applications.save(null,form));var docs=ctx.getBean(SupportingDocumentService.class);
                UUID doc=f.as(f.applicant,()->docs.upload(id,UUID.randomUUID(),0,"OTHER_REQUIRED_SUPPORT",null,f.png(),"fictional.png","image/png"));
                f.resubmit(id);f.recommend(id,HeadDecision.FOR_APPROVAL);f.decide(id,AuthorityDecision.APPROVE);
                f.as(f.certifier,()->{docs.review(id,doc,"ACCEPTED","Fictional staging review");return null;});f.finish(id);
                var pdfs=ctx.getBean(Form6DocumentService.class);hash=f.as(f.applicant,()->pdfs.generate(id,false)).sha256();
                assertThat(f.as(f.applicant,()->pdfs.generate(id,false)).sha256()).isEqualTo(hash);assertThat(f.count("leave_hr_certifications",id)).isEqualTo(1);
                for(String forbidden:List.of("ALTER TABLE leave_transactions DISABLE TRIGGER ALL","DROP TABLE leave_transactions CASCADE",
                    "CREATE TABLE bypass(id int)","CREATE OR REPLACE FUNCTION reject_foundation_history_mutation() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN RETURN NEW; END'",
                    "TRUNCATE leave_supporting_documents CASCADE","SET session_replication_role=replica","DELETE FROM flyway_schema_history","UPDATE leave_transactions SET amount=0"))
                    assertThatThrownBy(()->f.jdbc.execute(forbidden)).isInstanceOf(org.springframework.dao.DataAccessException.class);
                int port=((ServletWebServerApplicationContext)ctx).getWebServer().getPort();var client=HttpClient.newHttpClient();
                for(String health:List.of("liveness","readiness")){
                    var result=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/actuator/health/"+health)).build(),HttpResponse.BodyHandlers.ofString());
                    assertThat(result.statusCode()).isEqualTo(200);assertThat(result.body()).isEqualTo("{\"status\":\"UP\"}");
                }
                var login=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/login")).header("X-Forwarded-Proto","https").build(),HttpResponse.BodyHandlers.discarding());
                assertThat(login.headers().firstValue("strict-transport-security")).isPresent();
                assertThat(login.headers().allValues("set-cookie")).anyMatch(v->v.contains("Secure")&&v.contains("HttpOnly")&&v.contains("SameSite=Lax"));
            }
            var destination=Files.createDirectory(temp.resolve("backups"));String shell=System.getProperty("os.name").startsWith("Windows")?"powershell":"pwsh";
            command(List.of(shell,"-NoProfile","-ExecutionPolicy","RemoteSigned","-File","ops/Backup.ps1","-PgBin",pgBin,"-Destination",destination.toString(),"-RetentionDays","7","-WritesStopped"),source,release);
            Path manifest;try(var paths=Files.list(destination)){manifest=paths.filter(p->p.toString().endsWith(".json")).findFirst().orElseThrow();}
            admin("REVOKE ALL ON DATABASE "+replacement+" FROM PUBLIC");admin("GRANT CONNECT,CREATE ON DATABASE "+replacement+" TO "+release);admin("GRANT CONNECT ON DATABASE "+replacement+" TO "+runtime);
            command(List.of(shell,"-NoProfile","-ExecutionPolicy","RemoteSigned","-File","ops/Restore.ps1","-PgBin",pgBin,"-Manifest",manifest.toString(),"-ReplacementDatabase",replacement),replacement,release);
            admin("REVOKE CREATE ON DATABASE "+replacement+" FROM "+release);grants(replacement);
            try(var ctx=boot(replacement,false)){
                var jdbc=ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT content_sha256 FROM leave_form6_documents WHERE application_id=?",String.class,id)).isEqualTo(hash);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_hr_certifications WHERE application_id=?",Integer.class,id)).isEqualTo(1);
            }
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            admin("DROP DATABASE IF EXISTS "+source+" WITH (FORCE)");admin("DROP DATABASE IF EXISTS "+replacement+" WITH (FORCE)");
            admin("DROP ROLE IF EXISTS "+runtime);admin("DROP ROLE IF EXISTS "+release);
        }
    }
}
