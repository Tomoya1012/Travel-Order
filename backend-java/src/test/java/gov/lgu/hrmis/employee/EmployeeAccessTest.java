package gov.lgu.hrmis.employee;

import gov.lgu.hrmis.employee.service.EmployeeAccess;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import static org.assertj.core.api.Assertions.*;

class EmployeeAccessTest {
    @Test
    void configurationGrantsOnlyExplicitPersonnelRoles() {
        var admin = UsernamePasswordAuthenticationToken.authenticated("admin", null, AuthorityUtils.createAuthorityList("ROLE_SYSTEM_ADMIN"));
        var hr = UsernamePasswordAuthenticationToken.authenticated("hr", null, AuthorityUtils.createAuthorityList("ROLE_HR"));
        var employee = UsernamePasswordAuthenticationToken.authenticated("employee", null, AuthorityUtils.createAuthorityList("ROLE_EMPLOYEE"));
        assertThat(new EmployeeAccess("HR").canMaintain(admin)).isFalse();
        assertThat(new EmployeeAccess("HR").canMaintain(hr)).isTrue();
        assertThat(new EmployeeAccess("HR, SYSTEM_ADMIN").canMaintain(admin)).isTrue();
        assertThat(new EmployeeAccess("SYSTEM_ADMIN").canMaintain(hr)).isFalse();
        assertThat(new EmployeeAccess("HR, SYSTEM_ADMIN").canMaintain(employee)).isFalse();
        assertThat(new EmployeeAccess("").canMaintain(hr)).isFalse();
        assertThat(new EmployeeAccess("HR").canMaintain(null)).isFalse();
        assertThat(new EmployeeAccess("HR").canMaintain(UsernamePasswordAuthenticationToken.unauthenticated("hr", "unused"))).isFalse();
    }

    @Test
    void invalidOrOverbroadRoleConfigurationCannotStart() {
        assertThatThrownBy(() -> new EmployeeAccess("EMPLOYEE")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EmployeeAccess("HR,TYPO")).isInstanceOf(IllegalArgumentException.class);
    }
}
