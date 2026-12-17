package gov.lgu.hrmis.identity;

import gov.lgu.hrmis.identity.bootstrap.EmergencyRecoveryRunner;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.audit.AuditService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmergencyRecoveryRunnerTest {
    @ParameterizedTest @ValueSource(strings={"disabled","web","missing","command-line-secret"})
    void unsafeOrIncompleteConfigurationCannotRecover(String mode){
        var env=new MockEnvironment().withProperty("spring.main.web-application-type",mode.equals("web")?"servlet":"none")
            .withProperty("HRMIS_EMERGENCY_ENABLED",mode.equals("disabled")?"false":"true");
        var users=mock(UserAccountRepository.class);var roles=mock(UserRoleRepository.class);var audit=mock(AuditService.class);
        var runner=new EmergencyRecoveryRunner(env,mock(ConfigurableApplicationContext.class),users,roles,mock(PasswordEncoder.class),audit,mock(PlatformTransactionManager.class));
        var args=mode.equals("command-line-secret")?new DefaultApplicationArguments("--HRMIS_EMERGENCY_SECRET_FILE=forbidden"):new DefaultApplicationArguments();
        assertThatThrownBy(()->runner.run(args)).isInstanceOfAny(IllegalArgumentException.class,IllegalStateException.class);
        verifyNoInteractions(users,roles,audit);
    }
}
