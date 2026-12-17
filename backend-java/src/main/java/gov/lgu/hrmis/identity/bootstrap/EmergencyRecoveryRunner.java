package gov.lgu.hrmis.identity.bootstrap;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.repository.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.boot.*;
import org.springframework.context.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

@Component @Profile("emergency-recovery")
public class EmergencyRecoveryRunner implements ApplicationRunner {
    private final Environment env; private final ConfigurableApplicationContext context;
    private final EmergencyAccountRecovery recovery;
    public EmergencyRecoveryRunner(Environment env,ConfigurableApplicationContext context,UserAccountRepository users,UserRoleRepository roles,PasswordEncoder passwords,AuditService audit,PlatformTransactionManager transactions){
        this.env=env;this.context=context;recovery=new EmergencyAccountRecovery(users,roles,passwords,audit,transactions);
    }
    @Override public void run(ApplicationArguments args)throws Exception{
        if(!"none".equalsIgnoreCase(env.getProperty("spring.main.web-application-type"))
            ||context instanceof org.springframework.web.context.WebApplicationContext
            ||!"true".equals(env.getProperty("HRMIS_EMERGENCY_ENABLED")))
            throw new IllegalStateException("Emergency recovery requires explicit enablement and spring.main.web-application-type=none.");
        if(args.getOptionNames().stream().anyMatch(n->n.startsWith("HRMIS_EMERGENCY_")))
            throw new IllegalArgumentException("Supply emergency configuration through protected environment storage, not command-line arguments.");
        String path=required("HRMIS_EMERGENCY_SECRET_FILE");byte[] bytes;
        try(var input=Files.newInputStream(Path.of(path))){bytes=input.readNBytes(257);}
        if(bytes.length>256)throw new IllegalArgumentException("Invalid emergency material file.");
        recovery.recover(true,required("HRMIS_EMERGENCY_SECRET_SHA256"),new String(bytes,StandardCharsets.UTF_8).strip(),
            UUID.fromString(required("HRMIS_EMERGENCY_ACCOUNT_ID")),Long.parseLong(required("HRMIS_EMERGENCY_CREDENTIALS_VERSION")),
            required("HRMIS_EMERGENCY_TEMPORARY_PASSWORD"),required("HRMIS_EMERGENCY_REFERENCE"));
        System.out.println("Emergency recovery completed for the specified account. Rotate emergency material and restart normally; password change is required.");
        context.close();
    }
    private String required(String key){String value=env.getProperty(key);if(value==null||value.isBlank())throw new IllegalArgumentException("Missing emergency configuration: "+key);return value;}
}
