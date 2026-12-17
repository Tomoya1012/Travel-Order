package gov.lgu.hrmis.identity.service;

import gov.lgu.hrmis.identity.dto.AccountView;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import gov.lgu.hrmis.employee.dto.AssignmentOption;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class AccountDirectory {
    private final UserAccountRepository accounts;
    private final UserRoleRepository roles;
    private final EmployeeRepository employees;

    public AccountDirectory(UserAccountRepository accounts, UserRoleRepository roles, EmployeeRepository employees) {
        this.accounts = accounts; this.roles = roles; this.employees = employees;
    }

    public List<AccountView> list() { return accounts.findAllByOrderByUsernameAsc().stream().map(this::view).toList(); }

    public AccountView get(UUID id) {
        return view(accounts.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Account not found.")));
    }

    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public List<AssignmentOption> employeeOptions() {
        return employees.findAllByOrderByLastNameAscFirstNameAscEmployeeNoAsc().stream()
                .filter(employee -> employee.isActive() && !accounts.existsByEmployee_Id(employee.getId()))
                .map(employee -> new AssignmentOption(employee.getId(), employee.getEmployeeNo() + " - "
                        + employee.getLastName() + ", " + employee.getFirstName(), true)).toList();
    }

    private AccountView view(UserAccount account) {
        var employee = account.getEmployee();
        return new AccountView(account.getId(), account.getUsername(), account.getEmail(), employee == null ? null
                : employee.getEmployeeNo() + " - " + employee.getLastName() + ", " + employee.getFirstName(),
                roles.findAllByUser_Id(account.getId()).stream().map(assignment -> assignment.getRole().getCode().name()).sorted().toList(),
                account.isEnabled(), account.isAccountLocked(), account.isPasswordChangeRequired(), account.getCredentialsVersion());
    }
}
