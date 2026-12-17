package gov.lgu.hrmis.security;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.Role;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountAuthenticationServiceTest {

    @Mock private UserAccountRepository accounts;
    @Mock private UserRoleRepository roles;
    @Mock private AuditService audit;

    private final PasswordEncoder passwords = new DelegatingPasswordEncoder("bcrypt",
            Map.of("bcrypt", new BCryptPasswordEncoder(4)));
    private AccountAuthenticationService service;
    private UserAccount account;

    @BeforeEach
    void prepare() {
        service = new AccountAuthenticationService(accounts, roles, passwords, audit, 3);
        account = new UserAccount(null, "Exact.User", null, passwords.encode("correct-password"));
        ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
    }

    @Test
    void correctPasswordResetsFailuresAndLoadsOnlyExplicitRolesWithoutRetainingPassword() {
        account.enable();
        account.recordFailedLogin(3);
        when(accounts.findByUsernameForAuthentication("Exact.User")).thenReturn(Optional.of(account));
        Role administrator = new Role(RoleCode.SYSTEM_ADMIN, "Administrator", null);
        ReflectionTestUtils.setField(administrator, "id", UUID.randomUUID());
        when(roles.findAllByUser_Id(account.getId())).thenReturn(List.of(new UserRole(account, administrator, null)));

        var authenticated = new DatabaseAuthenticationProvider(service).authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("Exact.User", "correct-password"));

        assertThat(authenticated.isAuthenticated()).isTrue();
        assertThat(authenticated.getCredentials()).isNull();
        AccountPrincipal principal = (AccountPrincipal) authenticated.getPrincipal();
        assertThat(principal.getUserId()).isEqualTo(account.getId());
        assertThat(principal.getPassword()).isEmpty();
        assertThat(principal.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_SYSTEM_ADMIN");
        assertThat(account.getFailedLoginAttempts()).isZero();
        assertThat(account.getLastLoginAt()).isNotNull();
        verify(audit).record(account.getId(), "USER_ACCOUNT", account.getId(), "LOGIN_SUCCESS", Map.of(), Map.of());
    }

    @Test
    void failedPasswordsLockAtConfiguredThresholdAndCorrectPasswordCannotBypassLock() {
        account.enable();
        when(accounts.findByUsernameForAuthentication("Exact.User")).thenReturn(Optional.of(account));
        assertThat(service.authenticate("Exact.User", "incorrect")).isEmpty();
        assertThat(account.isAccountLocked()).isFalse();
        assertThat(service.authenticate("Exact.User", "incorrect")).isEmpty();
        assertThat(service.authenticate("Exact.User", "incorrect")).isEmpty();
        assertThat(account.isAccountLocked()).isTrue();
        assertThat(account.getFailedLoginAttempts()).isEqualTo(3);
        assertThat(service.authenticate("Exact.User", "correct-password")).isEmpty();
        assertThat(account.getFailedLoginAttempts()).isEqualTo(3);
        assertThat(account.getLastLoginAt()).isNull();
        verifyNoInteractions(roles);
        verify(audit, times(4)).record(isNull(), eq("USER_ACCOUNT"), eq(account.getId()), eq("LOGIN_FAILURE"),
                any(), any());
        verify(audit).record(null, "USER_ACCOUNT", account.getId(), "ACCOUNT_LOCKED", Map.of(),
                Map.of("failedLoginAttempts", 3));
    }

    @Test
    void disabledAccountCannotAuthenticateEvenWithCorrectPassword() {
        when(accounts.findByUsernameForAuthentication("Exact.User")).thenReturn(Optional.of(account));
        assertThat(service.authenticate("Exact.User", "correct-password")).isEmpty();
        assertThat(account.getLastLoginAt()).isNull();
        assertThat(account.getFailedLoginAttempts()).isZero();
        verifyNoInteractions(roles);
        verify(audit).record(null, "USER_ACCOUNT", account.getId(), "LOGIN_FAILURE", Map.of(),
                Map.of("failedLoginAttempts", 0));
    }

    @Test
    void usernameLookupPreservesCaseAndUnknownIdentityHasGenericFailure() {
        when(accounts.findByUsernameForAuthentication("exact.user")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> new DatabaseAuthenticationProvider(service).authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated("exact.user", "correct-password")))
                .isInstanceOf(BadCredentialsException.class).hasMessage("Invalid username or password");
        verify(accounts, never()).findByUsernameForAuthentication("Exact.User");
        verify(audit).record(null, "USER_ACCOUNT", null, "LOGIN_FAILURE", Map.of(), Map.of());
        verifyNoInteractions(roles);
    }

    @Test
    void malformedStoredHashFailsClosedAndCountsAsFailedLogin() {
        account.enable();
        ReflectionTestUtils.setField(account, "passwordHash", "{unknown}unsupported");
        when(accounts.findByUsernameForAuthentication("Exact.User")).thenReturn(Optional.of(account));
        assertThat(service.authenticate("Exact.User", "correct-password")).isEmpty();
        assertThat(account.getFailedLoginAttempts()).isEqualTo(1);
        verifyNoInteractions(roles);
    }

    @Test
    void invalidLockoutConfigurationFailsStartup() {
        for (int threshold : List.of(0, -1, 101)) {
            assertThatThrownBy(() -> new AccountAuthenticationService(accounts, roles, passwords, audit, threshold))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
