package gov.lgu.hrmis.operations;

import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/** Validate the effective deployment contract before database or web initialization. */
public final class ProductionEnvironment implements EnvironmentPostProcessor, Ordered {
    @Override public int getOrder(){return Ordered.LOWEST_PRECEDENCE;}
    @Override public void postProcessEnvironment(ConfigurableEnvironment env,SpringApplication app){validate(env);}
    public static void validate(ConfigurableEnvironment e){
        var profiles=Set.of(e.getActiveProfiles());
        boolean release=profiles.contains("prod-release");
        if(!release&&!profiles.contains("prod"))return;
        if(profiles.size()!=1)reject("Use exactly one production profile; bootstrap, emergency, test and development profiles must be separate maintenance invocations.");
        for(String key:List.of("DB_URL","HRMIS_DB_SCHEMA",release?"MIGRATION_DB_USERNAME":"DB_USERNAME",release?"MIGRATION_DB_PASSWORD":"DB_PASSWORD"))required(e,key);
        String url=e.getProperty("DB_URL");
        if(!url.startsWith("jdbc:postgresql://")||url.matches("(?is).*([?&](user|password)=|@).*")||url.contains("${"))reject("DB_URL must be an explicit PostgreSQL URL without embedded credentials.");
        if(!e.getProperty("HRMIS_DB_SCHEMA").matches("[a-z][a-z0-9_]{0,62}")||"public".equals(e.getProperty("HRMIS_DB_SCHEMA")))reject("Use an explicit dedicated lowercase database schema.");
        equal(e,"spring.datasource.url",url);
        equal(e,"spring.datasource.username",e.getProperty(release?"MIGRATION_DB_USERNAME":"DB_USERNAME"));
        equal(e,"spring.datasource.password",e.getProperty(release?"MIGRATION_DB_PASSWORD":"DB_PASSWORD"));
        equal(e,"spring.datasource.hikari.schema",e.getProperty("HRMIS_DB_SCHEMA"));
        equal(e,"spring.datasource.hikari.data-source-properties.logServerErrorDetail","false");
        equal(e,"spring.jpa.properties.hibernate.default_schema",e.getProperty("HRMIS_DB_SCHEMA"));
        for(String key:List.of("HRMIS_BOOTSTRAP_USERNAME","HRMIS_BOOTSTRAP_PASSWORD","HRMIS_EMERGENCY_ENABLED","HRMIS_EMERGENCY_SECRET_FILE","HRMIS_EMERGENCY_SECRET_SHA256","HRMIS_EMERGENCY_TEMPORARY_PASSWORD","HRMIS_EMERGENCY_ACCOUNT_ID"))
            if(e.containsProperty(key)&&!e.getProperty(key,"").isBlank())reject("Remove maintenance configuration from the normal release/runtime environment.");
        if(!release&&(e.containsProperty("MIGRATION_DB_PASSWORD")||e.containsProperty("MIGRATION_DB_USERNAME")))reject("Migration credentials must not be available to the runtime process.");
        equal(e,"hrmis.business-zone","Asia/Manila");equal(e,"spring.jpa.hibernate.ddl-auto","validate");
        equal(e,"spring.jpa.properties.hibernate.jdbc.time_zone","UTC");equal(e,"spring.flyway.clean-disabled","true");
        equal(e,"spring.flyway.enabled",Boolean.toString(release));equal(e,"spring.jpa.show-sql","false");
        equal(e,"debug","false");equal(e,"trace","false");equal(e,"logging.level.root","INFO");
        equal(e,"logging.level.org.springframework","INFO");equal(e,"logging.level.org.hibernate","WARN");
        equal(e,"logging.level.org.apache.pdfbox","OFF");
        equal(e,"management.endpoints.web.exposure.include","health");
        equal(e,"management.endpoint.health.show-details","never");equal(e,"management.endpoint.health.show-components","never");
        if(release){
            equal(e,"spring.main.web-application-type","none");equal(e,"spring.flyway.url",url);
            equal(e,"spring.flyway.user",e.getProperty("MIGRATION_DB_USERNAME"));equal(e,"spring.flyway.password",e.getProperty("MIGRATION_DB_PASSWORD"));
            equal(e,"spring.flyway.validate-on-migrate","true");equal(e,"spring.flyway.create-schemas","false");
            equal(e,"spring.flyway.default-schema",e.getProperty("HRMIS_DB_SCHEMA"));
        }else{
            equal(e,"logging.level.org.springframework.web.servlet.mvc.method.annotation.HttpEntityMethodProcessor","INFO");
            equal(e,"server.address","127.0.0.1");equal(e,"server.forward-headers-strategy","native");
            equal(e,"server.tomcat.remoteip.internal-proxies","127\\.0\\.0\\.1|0:0:0:0:0:0:0:1|::1");
            equal(e,"server.servlet.session.cookie.secure","true");equal(e,"server.servlet.session.cookie.http-only","true");
            equal(e,"server.servlet.session.cookie.same-site","lax");
        }
    }
    private static void required(ConfigurableEnvironment e,String key){String value=e.getProperty(key);if(value==null||value.isBlank()||value.contains("${"))reject("Missing required deployment setting: "+key);}
    private static void equal(ConfigurableEnvironment e,String key,String expected){if(!Objects.equals(e.getProperty(key),expected))reject("Unsafe or missing production setting: "+key);}
    private static void reject(String message){throw new IllegalStateException(message);}
}
