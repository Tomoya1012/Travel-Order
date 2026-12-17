package gov.lgu.hrmis.security;

import gov.lgu.hrmis.identity.entity.Role;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SessionAccountServiceTest {

    @Mock private UserAccountRepository accounts;
    @Mock private UserRoleRepository roles;
    private SessionAccountService service;
    private UserAccount account;
    private AccountPrincipal principal;

    @BeforeEach
    void prepare() {
        service = new SessionAccountService(accounts, roles);
        account = new UserAccount(null, "fictional-admin", null, "unused-hash");
        ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
        principal = new AccountPrincipal(account.getId(), account.getUsername(),
                List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN")));
    }

    @Test
    void onlyCurrentExplicitRolesKeepTheSessionValid() {
        account.enable();
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        Role administrator = new Role(RoleCode.SYSTEM_ADMIN, "Administrator", null);
        ReflectionTestUtils.setField(administrator, "id", UUID.randomUUID());
        when(roles.findAllByUser_Id(account.getId()))
                .thenReturn(List.of(new UserRole(account, administrator, null)))
                .thenReturn(List.of());
        assertThat(service.isCurrent(principal)).isTrue();
        assertThat(service.isCurrent(principal)).isFalse();
    }

    @Test
    void disabledAndLockedAccountsLoseExistingSessions() {
        when(accounts.findById(account.getId())).thenReturn(Optional.of(account));
        assertThat(service.isCurrent(principal)).isFalse();
        account.enable();
        account.recordFailedLogin(1);
        assertThat(service.isCurrent(principal)).isFalse();
        verifyNoInteractions(roles);
    }

    @Test
    void missingAndRenamedAccountsLoseExistingSessions() {
        when(accounts.findById(account.getId())).thenReturn(Optional.empty(), Optional.of(account));
        assertThat(service.isCurrent(principal)).isFalse();
        account.enable();
        ReflectionTestUtils.setField(account, "username", "renamed-admin");
        assertThat(service.isCurrent(principal)).isFalse();
        verifyNoInteractions(roles);
    }
}
