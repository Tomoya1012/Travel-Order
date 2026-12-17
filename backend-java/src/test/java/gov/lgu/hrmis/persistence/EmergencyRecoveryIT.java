package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.bootstrap.*;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.dto.PasswordResetForm;
import gov.lgu.hrmis.identity.service.AccountManagementService;
import gov.lgu.hrmis.security.*;
import gov.lgu.hrmis.audit.AuditService;
import java.security.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class EmergencyRecoveryIT extends WorkIntegrationSupport {
    static final String PASSWORD="Fictional test password 2026!",TEMP="Fictional recovery password 2026!";
    @Autowired PlatformTransactionManager transactions; @Autowired AuditService audit;
    @Autowired AccountAuthenticationService authentication; @Autowired SessionAccountService sessions;
    @Autowired AccountManagementService management; @Autowired LoginAttemptThrottle throttle;
    @Autowired ApplicationContext context; @Autowired MockMvc mvc;
    EmergencyAccountRecovery recovery;String material,digest;
    @BeforeEach void emergencyMaterial()throws Exception{
        byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);material=HexFormat.of().formatHex(bytes);digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        recovery=new EmergencyAccountRecovery(users,userRoles,encoder,audit,transactions);
    }
    void recover(UserAccount target){recovery.recover(true,digest,material,target.getId(),0,TEMP,"Fictional verified operator incident");}
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"HR","SYSTEM_ADMIN"})
    void allRecoveryOfficersLockedCanRestoreExactlyOneWithoutRoleEscalation(RoleCode role)throws Exception{
        var target=role==RoleCode.HR?hr:admin;var old=principal(target);
        var before=jdbc.queryForList("SELECT user_id,role_id FROM user_roles ORDER BY user_id,role_id");
        for(var officer:List.of(admin,hr))for(int i=0;i<5;i++)assertThat(authentication.authenticate(officer.getUsername(),"wrong")).isEmpty();
        assertThat(users.findById(admin.getId()).orElseThrow().isAccountLocked()).isTrue();assertThat(users.findById(hr.getId()).orElseThrow().isAccountLocked()).isTrue();
        recover(target);var restored=users.findById(target.getId()).orElseThrow();
        assertThat(restored.isAccountLocked()).isFalse();assertThat(restored.getFailedLoginAttempts()).isZero();assertThat(restored.isPasswordChangeRequired()).isTrue();assertThat(restored.getCredentialsVersion()).isEqualTo(1);
        assertThat(encoder.matches(TEMP,restored.getPasswordHash())).isTrue();assertThat(sessions.isCurrent(old)).isFalse();
        assertThat(jdbc.queryForList("SELECT user_id,role_id FROM user_roles ORDER BY user_id,role_id")).isEqualTo(before);
        var fresh=authentication.authenticate(target.getUsername(),TEMP).orElseThrow();
        mvc.perform(get("/").with(user(fresh))).andExpect(redirectedUrl("/account/password"));
        mvc.perform(get("/").with(user(old))).andExpect(redirectedUrlPattern("**/login"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action='ACCOUNT_LOCKED' AND entity_id IN (?,?)",Integer.class,admin.getId(),hr.getId())).isEqualTo(2);
        String event=jdbc.queryForObject("SELECT to_jsonb(a)::text FROM audit_logs a WHERE action='EMERGENCY_ACCOUNT_RECOVERED' AND entity_id=?",String.class,target.getId());
        assertThat(event).contains("NON_WEB_MAINTENANCE","Fictional verified operator incident").doesNotContain(TEMP,material,digest,restored.getPasswordHash());
    }
    @Test void recoveryIsAbsentAndDisabledByDefault(){assertThat(context.getBeansOfType(EmergencyRecoveryRunner.class)).isEmpty();assertThat(context.getBeansOfType(EmergencyAccountRecovery.class)).isEmpty();assertThatThrownBy(()->recovery.recover(false,digest,material,admin.getId(),0,TEMP,"incident")).isInstanceOf(AccessDeniedException.class);}
    @ParameterizedTest @ValueSource(strings={"missing","invalid","wrong"})
    void invalidMaterialCannotChangeAnAccount(String mode){String supplied=mode.equals("missing")?null:mode.equals("invalid")?"not-key-material":HexFormat.of().formatHex(new byte[32]);assertThatThrownBy(()->recovery.recover(true,digest,supplied,admin.getId(),0,TEMP,"incident")).isInstanceOf(AccessDeniedException.class);assertThat(users.findById(admin.getId()).orElseThrow().getCredentialsVersion()).isZero();}
    @Test void ordinaryAuthenticatedUserCannotInvokeRecoveryOrPublicEndpoint()throws Exception{
        var ordinary=account(RoleCode.EMPLOYEE);assertThatThrownBy(()->as(ordinary,()->{recover(admin);return null;})).isInstanceOf(AccessDeniedException.class);
        mvc.perform(post("/emergency-recovery").with(user(principal(ordinary))).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/emergency-recovery").with(csrf())).andExpect(redirectedUrlPattern("**/login"));
    }
    @Test void replayAndNonOfficerTargetsAreRejected(){var ordinary=account(RoleCode.EMPLOYEE);assertThatThrownBy(()->recover(ordinary)).isInstanceOf(AccessDeniedException.class);recover(admin);assertThatThrownBy(()->recover(admin)).isInstanceOf(AccessDeniedException.class);}
    @Test void disabledOfficerStaysDisabled(){jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=?",admin.getId());assertThatThrownBy(()->recover(admin)).isInstanceOf(AccessDeniedException.class);assertThat(users.findById(admin.getId()).orElseThrow().isEnabled()).isFalse();}
    @Test void auditFailureRollsBackRecovery(){
        String before=users.findById(admin.getId()).orElseThrow().getPasswordHash();
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT emergency_audit_failure CHECK(action<>'EMERGENCY_ACCOUNT_RECOVERED') NOT VALID");
        try{assertThatThrownBy(()->recover(admin)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);}finally{jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT emergency_audit_failure");}
        var after=users.findById(admin.getId()).orElseThrow();assertThat(after.getPasswordHash()).isEqualTo(before);assertThat(after.getCredentialsVersion()).isZero();
    }
    @Test void nonWebCommandConsumesProtectedMaterialAndClosesContext(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory)throws Exception{
        var file=directory.resolve("ephemeral-test-material");java.nio.file.Files.writeString(file,material);
        var env=new org.springframework.mock.env.MockEnvironment().withProperty("spring.main.web-application-type","none")
            .withProperty("HRMIS_EMERGENCY_ENABLED","true").withProperty("HRMIS_EMERGENCY_SECRET_FILE",file.toString())
            .withProperty("HRMIS_EMERGENCY_SECRET_SHA256",digest).withProperty("HRMIS_EMERGENCY_ACCOUNT_ID",admin.getId().toString())
            .withProperty("HRMIS_EMERGENCY_CREDENTIALS_VERSION","0").withProperty("HRMIS_EMERGENCY_TEMPORARY_PASSWORD",TEMP)
            .withProperty("HRMIS_EMERGENCY_REFERENCE","Fictional command verification");
        Map<String,Object> properties=new HashMap<>();
        for(String key:List.of("spring.datasource.url","spring.datasource.username","spring.datasource.password",
            "spring.datasource.hikari.schema","spring.flyway.schemas","spring.flyway.default-schema","spring.jpa.properties.hibernate.default_schema"))
            properties.put(key,context.getEnvironment().getRequiredProperty(key));
        for(String key:List.of("spring.main.web-application-type","HRMIS_EMERGENCY_ENABLED","HRMIS_EMERGENCY_SECRET_FILE",
            "HRMIS_EMERGENCY_SECRET_SHA256","HRMIS_EMERGENCY_ACCOUNT_ID","HRMIS_EMERGENCY_CREDENTIALS_VERSION",
            "HRMIS_EMERGENCY_TEMPORARY_PASSWORD","HRMIS_EMERGENCY_REFERENCE"))properties.put(key,env.getRequiredProperty(key));
        try(var commandContext=new org.springframework.boot.builder.SpringApplicationBuilder(gov.lgu.hrmis.HrmisApplication.class)
            .web(org.springframework.boot.WebApplicationType.NONE).profiles("test","emergency-recovery")
            .initializers(c->c.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("protected-test-configuration",properties)))
            .run()){
            assertThat(commandContext.isActive()).isFalse();
        }
        assertThat(users.findById(admin.getId()).orElseThrow().isPasswordChangeRequired()).isTrue();
    }
    @Test void assistedResetClearsOnlyTargetsThrottleAfterCommit(){
        var one=account(RoleCode.EMPLOYEE);var two=account(RoleCode.EMPLOYEE);String source=unique();
        for(int i=0;i<10;i++){throttle.allow(one.getUsername(),source);throttle.allow(two.getUsername(),source);}
        assertThat(throttle.allow(one.getUsername(),source)).isFalse();
        var form=new PasswordResetForm();form.setTemporaryPassword(TEMP);form.setConfirmPassword(TEMP);form.setOperatorPassword(PASSWORD);form.setIdentityVerified(true);form.setReason("Fictional assisted verification");form.setCredentialsVersion(0L);
        as(hr,()->{management.reset(one.getId(),form);return null;});
        assertThat(throttle.allow(one.getUsername(),source)).isTrue();assertThat(throttle.allow(two.getUsername(),source)).isFalse();
    }
    @Test void webThrottleBoundsFailuresWithoutChangingLockoutAuditOrEnumeratingAccounts()throws Exception{
        var target=account(RoleCode.EMPLOYEE);String absent=unique(),source="192.0.2.23";
        for(String name:List.of(target.getUsername(),absent))for(int i=0;i<12;i++)
            mvc.perform(post("/login").with(csrf()).with(r->{r.setRemoteAddr(source);return r;}).param("username",name).param("password","wrong"))
                .andExpect(redirectedUrl("/login?error"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action='LOGIN_FAILURE' AND entity_id=?",Integer.class,target.getId())).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action='ACCOUNT_LOCKED' AND entity_id=?",Integer.class,target.getId())).isEqualTo(1);
    }
}
