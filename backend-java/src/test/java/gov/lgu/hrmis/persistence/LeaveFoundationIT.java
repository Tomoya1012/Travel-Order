package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.authority.*;
import gov.lgu.hrmis.identity.dto.AccountEditForm;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.identity.service.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.transaction.*;
import gov.lgu.hrmis.leave.type.*;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.organization.department.*;
import gov.lgu.hrmis.organization.position.*;
import gov.lgu.hrmis.security.*;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class LeaveFoundationIT extends PostgresIntegrationTestSupport {
    static final LocalDate CUTOVER=LocalDate.of(2026,6,30);
    static final String PASSWORD="Fictional foundation password 2026!";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired UserRoleRepository userRoles;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments;
    @Autowired PositionRepository positions;
    @Autowired LeaveTypeRepository types;
    @Autowired LeaveAccountRepository accounts;
    @Autowired LeaveTransactionRepository transactions;
    @Autowired LeaveCreditService credits;
    @Autowired LeaveTypeService configuration;
    @Autowired SigningAuthorityService signing;
    @Autowired AccountManagementService management;
    @Autowired SessionAccountService sessions;
    UserAccount admin,hr;
    Employee employee;
    Department department;
    @BeforeEach void setup() {
        admin=account(RoleCode.SYSTEM_ADMIN);hr=account(RoleCode.HR);
        department=departments.saveAndFlush(new Department(unique(),"Fictional office"));
        var position=positions.saveAndFlush(new Position("Fictional position"));
        employee=employees.saveAndFlush(new Employee(unique(),department,position,"Example","Fictional",null,null,null,null,null));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @ParameterizedTest @EnumSource(RoleCode.class)
    void routesAndServicesEnforceLeastPrivilege(RoleCode role) throws Exception {
        var actor=account(role);var principal=principal(actor);
        for(String path:List.of("/admin/leave-types","/admin/signing-authorities","/accounts/"+admin.getId()+"/edit")) {
            mvc.perform(get(path).with(user(principal))).andExpect(status().is(role==RoleCode.SYSTEM_ADMIN?200:403));
            mvc.perform(post(path).with(user(principal)).with(csrf())).andExpect(status().is(role==RoleCode.SYSTEM_ADMIN?(path.endsWith("/edit")?400:405):403));
        }
        mvc.perform(get("/leave-credits").with(user(principal))).andExpect(status().is(role==RoleCode.HR?200:403));
        if(role!=RoleCode.HR) as(actor,()->{assertThatThrownBy(()->credits.initialize(opening("15.250"))).isInstanceOf(AccessDeniedException.class);return null;});
        if(role!=RoleCode.SYSTEM_ADMIN) as(actor,()->{
            assertThatThrownBy(()->configuration.save(null,typeForm())).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(()->signing.save(null,authority(account(RoleCode.DEPARTMENT_HEAD),department.getId(),CUTOVER,null))).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(()->management.edit(admin.getId(),edit(admin,true,Set.of(RoleCode.SYSTEM_ADMIN)))).isInstanceOf(AccessDeniedException.class);return null;
        });
    }

    @Test void pagesRenderAndCsrfIsRequired() throws Exception {
        for(String path:List.of("/admin/leave-types/new","/admin/signing-authorities/new","/accounts/"+hr.getId()+"/edit")) {
            mvc.perform(get(path).with(user(principal(admin)))).andExpect(status().isOk()).andExpect(content().string(not(containsString(admin.getPasswordHash()))));
            mvc.perform(post(path).with(user(principal(admin)))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/leave-credits/opening").with(user(principal(hr)))).andExpect(status().isOk());
        var id=as(hr,()->credits.initialize(opening("15.250")));
        mvc.perform(get("/leave-credits/{id}",id).with(user(principal(hr)))).andExpect(status().isOk()).andExpect(content().string(containsString("15.250")));
        mvc.perform(post("/leave-credits/{id}/adjustments",id).with(user(principal(hr)))).andExpect(status().isForbidden());
        mvc.perform(get("/leave-credits")).andExpect(status().is3xxRedirection());
    }

    @Test void administratorDisablesAndEnablesWithoutRevivingOldSessions() {
        var target=account(RoleCode.EMPLOYEE);var original=principal(target);
        as(admin,()->{management.edit(target.getId(),edit(target,false,Set.of(RoleCode.EMPLOYEE)));return null;});
        assertThat(users.findById(target.getId()).orElseThrow().isEnabled()).isFalse();
        assertThat(users.findById(target.getId()).orElseThrow().getCredentialsVersion()).isEqualTo(1);
        var disabled=users.findById(target.getId()).orElseThrow();
        as(admin,()->{management.edit(disabled.getId(),edit(disabled,true,Set.of(RoleCode.EMPLOYEE)));return null;});
        assertThat(users.findById(target.getId()).orElseThrow().getCredentialsVersion()).isEqualTo(2);
        assertThat(original.getCredentialsVersion()).isZero();
        assertThat(sessions.isCurrent(original)).isFalse();
        assertThat(events(target.getId(),"ACCOUNT_DISABLED")).isEqualTo(1);
        assertThat(events(target.getId(),"ACCOUNT_ENABLED")).isEqualTo(1);
    }

    @Test void roleChangesAreAuditedAndRejectStaleForm() {
        var target=account(RoleCode.EMPLOYEE);var form=edit(target,true,Set.of(RoleCode.HR,RoleCode.EMPLOYEE));
        as(admin,()->{management.edit(target.getId(),form);return null;});
        assertThat(roleCodes(target)).containsExactlyInAnyOrder("HR","EMPLOYEE");
        assertThat(events(target.getId(),"ROLE_ASSIGNED")).isEqualTo(1);
        as(admin,()->{assertThatThrownBy(()->management.edit(target.getId(),form)).isInstanceOf(MasterDataConflictException.class);return null;});
        var saved=users.findById(target.getId()).orElseThrow();
        as(admin,()->{management.edit(target.getId(),edit(saved,true,Set.of(RoleCode.EMPLOYEE)));return null;});
        assertThat(events(target.getId(),"ROLE_REMOVED")).isEqualTo(1);
    }

    @Test void accountChangesRequireConfirmationAndCannotRemoveOwnAdminAccess() {
        var target=account(RoleCode.EMPLOYEE);var form=edit(target,false,Set.of(RoleCode.EMPLOYEE));form.setOperatorPassword("incorrect");
        as(admin,()->{
            assertThatThrownBy(()->management.edit(target.getId(),form)).isInstanceOf(AccountOperationException.class);
            assertThatThrownBy(()->management.edit(admin.getId(),edit(admin,false,Set.of(RoleCode.SYSTEM_ADMIN)))).isInstanceOf(AccountOperationException.class);
            return null;
        });
        assertThat(users.findById(target.getId()).orElseThrow().isEnabled()).isTrue();
    }

    @Test void accountAuditFailureRollsBackRolesAndStatus() {
        var target=account(RoleCode.EMPLOYEE);
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT foundation_audit_failure CHECK (action <> 'ROLE_REMOVED') NOT VALID");
        try {
            as(admin,()->{assertThatThrownBy(()->management.edit(target.getId(),edit(target,false,Set.of(RoleCode.HR)))).isInstanceOf(DataIntegrityViolationException.class);return null;});
            assertThat(roleCodes(target)).containsExactly("EMPLOYEE");
            assertThat(users.findById(target.getId()).orElseThrow().isEnabled()).isTrue();
            assertThat(events(target.getId(),"ACCOUNT_DISABLED")).isZero();
        } finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT foundation_audit_failure"); }
    }

    @Test void verifiedJuneOpeningsSupportMultipleLeaveTypesAndDerivedBalance() {
        var vl=opening("15.250");var sl=opening("30.000");sl.setLeaveTypeId(types.findByCode("SL").orElseThrow().getId());
        var vlId=as(hr,()->credits.initialize(vl));var slId=as(hr,()->credits.initialize(sl));
        as(hr,()->{
            assertThat(credits.balance(vlId,CUTOVER)).isEqualByComparingTo("15.250");
            assertThat(credits.balance(slId,CUTOVER)).isEqualByComparingTo("30.000");
            assertThat(credits.balance(vlId,CUTOVER.minusDays(1))).isEqualByComparingTo("0");
            assertThat(credits.get(vlId).verifiedBy()).isEqualTo(hr.getId());
            assertThat(credits.get(vlId).verifiedAt()).isNotNull();
            assertThat(credits.ledger(vlId)).singleElement().satisfies(t->{
                assertThat(t.type()).isEqualTo(TransactionType.OPENING_BALANCE);assertThat(t.source()).isEqualTo("VERIFIED_IMPORT");
            });return null;
        });
        assertThat(events(vlId,"OPENING_BALANCE_CREATED")).isEqualTo(1);
    }

    @Test void duplicateOpeningRetryIsIdempotentButChangedSetupIsRejected() {
        var form=opening("0.000");var id=as(hr,()->credits.initialize(form));
        assertThat(as(hr,()->credits.initialize(form))).isEqualTo(id);
        form.setEffectiveDate(CUTOVER.plusDays(1));
        as(hr,()->{assertThatThrownBy(()->credits.initialize(form)).isInstanceOf(MasterDataConflictException.class);return null;});
        assertThat(transactions.findAllByLeaveAccountIdOrderByEffectiveDateAscCreatedAtAscIdAsc(id)).hasSize(1);
    }

    @Test void creditDebitAndCompensatingEntriesPreserveOriginals() {
        var id=as(hr,()->credits.initialize(opening("15.250")));
        var debit=adjustment(TransactionType.ADJUSTMENT_DEBIT,"3.000");
        var original=as(hr,()->credits.adjust(id,debit));
        var correction=adjustment(TransactionType.ADJUSTMENT_CREDIT,"1.250");correction.setCompensatesId(original);
        as(hr,()->{
            credits.adjust(id,correction);
            assertThat(credits.balance(id,CUTOVER)).isEqualByComparingTo("15.250");
            assertThat(credits.balance(id,CUTOVER.plusDays(1))).isEqualByComparingTo("13.500");
            assertThat(credits.ledger(id)).hasSize(3);
            return null;
        });
        assertThat(transactions.findById(original).orElseThrow().getAmount()).isEqualByComparingTo("3");
        assertThat(events(id,"CREDIT_ADJUSTMENT")).isEqualTo(2);
    }

    @Test void adjustmentRetryRequiresIdenticalPayload() {
        var id=as(hr,()->credits.initialize(opening("15.250")));
        var form=adjustment(TransactionType.ADJUSTMENT_CREDIT,"1.000");
        var first=as(hr,()->credits.adjust(id,form));
        assertThat(as(hr,()->credits.adjust(id,form))).isEqualTo(first);
        form.setAmount(new BigDecimal("2"));
        as(hr,()->{assertThatThrownBy(()->credits.adjust(id,form)).isInstanceOf(MasterDataConflictException.class);return null;});
        assertThat(events(id,"CREDIT_ADJUSTMENT")).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"-1","0.0001","100000000000.000"})
    void openingRejectsInvalidPrecisionAndAmounts(String amount) {
        as(hr,()->{assertThatThrownBy(()->credits.initialize(opening(amount))).isInstanceOf(ConstraintViolationException.class);return null;});
    }

    @Test void openingRequiresVerificationActiveEmployeeAndCreditType() {
        var form=opening("1");form.setVerified(false);
        as(hr,()->{assertThatThrownBy(()->credits.initialize(form)).isInstanceOf(ConstraintViolationException.class);return null;});
        form.setVerified(true);form.setEffectiveDate(LocalDate.now().plusDays(1));
        as(hr,()->{assertThatThrownBy(()->credits.initialize(form)).isInstanceOf(FoundationValidationException.class);return null;});
        form.setEffectiveDate(CUTOVER);form.setEmployeeId(UUID.randomUUID());
        as(hr,()->{assertThatThrownBy(()->credits.initialize(form)).isInstanceOf(FoundationValidationException.class);return null;});
        var type=typeForm();type.setCreditBased(false);var typeId=as(admin,()->configuration.save(null,type));
        form.setEmployeeId(employee.getId());form.setLeaveTypeId(typeId);
        as(hr,()->{assertThatThrownBy(()->credits.initialize(form)).isInstanceOf(FoundationValidationException.class);return null;});
    }

    @Test void invalidAdjustmentDatesTypesAndCorrectionsAreRejected() {
        var id=as(hr,()->credits.initialize(opening("1")));
        var form=adjustment(TransactionType.DEDUCTION,"1");
        as(hr,()->{assertThatThrownBy(()->credits.adjust(id,form)).isInstanceOf(FoundationValidationException.class);return null;});
        form.setType(TransactionType.ADJUSTMENT_CREDIT);form.setEffectiveDate(CUTOVER.minusDays(1));
        as(hr,()->{assertThatThrownBy(()->credits.adjust(id,form)).isInstanceOf(FoundationValidationException.class);return null;});
        form.setEffectiveDate(CUTOVER.plusDays(1));form.setCompensatesId(transactions.findAllByLeaveAccountIdOrderByEffectiveDateAscCreatedAtAscIdAsc(id).getFirst().getId());
        as(hr,()->{assertThatThrownBy(()->credits.adjust(id,form)).isInstanceOf(FoundationValidationException.class);return null;});
        form.setCompensatesId(null);form.setAmount(BigDecimal.ZERO);
        as(hr,()->{assertThatThrownBy(()->credits.adjust(id,form)).isInstanceOf(ConstraintViolationException.class);return null;});
    }

    @ParameterizedTest @ValueSource(strings={"UPDATE","DELETE","TRUNCATE"})
    void databaseRejectsLedgerAndOpeningMetadataMutation(String operation) {
        var id=as(hr,()->credits.initialize(opening("1")));
        for (String table:List.of("leave_transactions","leave_accounts")) {
            String sql=switch(operation) {
                case "UPDATE" -> "UPDATE "+table+" SET "+(table.equals("leave_accounts")?"opening_balance":"amount")+"=9 WHERE "+(table.equals("leave_accounts")?"id":"leave_account_id")+"='"+id+"'";
                case "DELETE" -> "DELETE FROM "+table+" WHERE "+(table.equals("leave_accounts")?"id":"leave_account_id")+"='"+id+"'";
                default -> "TRUNCATE "+table+" CASCADE";
            };
            assertThatThrownBy(()->jdbc.execute(sql)).isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test void databaseRequiresOpeningAndUniqueEmployeeType() {
        var form=opening("1");as(hr,()->credits.initialize(form));
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_accounts(employee_id,leave_type_id,opening_balance,opening_as_of,verified_by) VALUES (?,?,?,?,?)",
            employee.getId(),form.getLeaveTypeId(),BigDecimal.ONE,CUTOVER,hr.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_accounts(employee_id,leave_type_id,opening_balance,opening_as_of,verified_by) VALUES (?,?,?,?,?)",
            employee.getId(),types.findByCode("SL").orElseThrow().getId(),BigDecimal.ONE,CUTOVER,hr.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void ledgerAuditFailureRollsBackOpeningAndAdjustment() {
        var form=opening("1");
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT foundation_audit_failure CHECK (action <> 'OPENING_BALANCE_CREATED') NOT VALID");
        try {
            as(hr,()->{assertThatThrownBy(()->credits.initialize(form)).isInstanceOf(DataIntegrityViolationException.class);return null;});
            assertThat(accounts.findByEmployeeIdAndLeaveTypeId(employee.getId(),form.getLeaveTypeId())).isEmpty();
        } finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT foundation_audit_failure"); }
        var id=as(hr,()->credits.initialize(form));
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT foundation_audit_failure CHECK (action <> 'CREDIT_ADJUSTMENT') NOT VALID");
        try {
            as(hr,()->{assertThatThrownBy(()->credits.adjust(id,adjustment(TransactionType.ADJUSTMENT_DEBIT,"1"))).isInstanceOf(DataIntegrityViolationException.class);return null;});
            assertThat(transactions.balance(id,LocalDate.now())).isEqualByComparingTo("1");
        } finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT foundation_audit_failure"); }
    }

    @Test void concurrentOpeningRetriesCreateOneAccountAndOneTransaction() throws Exception {
        var form=opening("15.250");var other=account(RoleCode.HR);
        var results=parallel(()->as(hr,()->credits.initialize(form)),()->as(other,()->credits.initialize(form)));
        assertThat(results.get(0)).isEqualTo(results.get(1));
        assertThat(events(results.get(0),"OPENING_BALANCE_CREATED")).isEqualTo(1);
    }

    @Test void concurrentAdjustmentsAreIdempotentAndDoNotLoseCredits() throws Exception {
        var id=as(hr,()->credits.initialize(opening("15.250")));var other=account(RoleCode.HR);
        var form=adjustment(TransactionType.ADJUSTMENT_DEBIT,"1");
        var results=parallel(()->as(hr,()->credits.adjust(id,form)),()->as(other,()->credits.adjust(id,form)));
        assertThat(results.get(0)).isEqualTo(results.get(1));
        var next=adjustment(TransactionType.ADJUSTMENT_CREDIT,"2");
        var third=adjustment(TransactionType.ADJUSTMENT_CREDIT,"3");
        parallel(()->as(hr,()->credits.adjust(id,next)),()->as(other,()->credits.adjust(id,third)));
        assertThat(transactions.balance(id,LocalDate.now())).isEqualByComparingTo("19.250");
    }

    @Test void leaveTypesAreExtensibleVersionedAndAudited() {
        var form=typeForm();var id=as(admin,()->configuration.save(null,form));
        form.setVersion(0L);form.setActive(false);form.setName("Revised fictional leave");
        as(admin,()->{configuration.save(id,form);assertThat(configuration.get(id).active()).isFalse();
            assertThatThrownBy(()->configuration.save(id,form)).isInstanceOf(MasterDataConflictException.class);return null;});
        assertThat(events(id,"CREATED")).isEqualTo(1);assertThat(events(id,"UPDATED")).isEqualTo(1);
    }

    @Test void usedLeaveTypeCannotChangeCreditBasisOrCode() {
        var form=typeForm();var id=as(admin,()->configuration.save(null,form));
        var opening=opening("1");opening.setLeaveTypeId(id);as(hr,()->credits.initialize(opening));
        form.setVersion(0L);form.setCreditBased(false);
        as(admin,()->{assertThatThrownBy(()->configuration.save(id,form)).isInstanceOf(FoundationValidationException.class);return null;});
    }

    @Test void authorityResolvesInclusiveDatesAndDepartmentScope() {
        var head=account(RoleCode.DEPARTMENT_HEAD);
        var form=authority(head,department.getId(),CUTOVER,CUTOVER.plusDays(10));
        var id=as(admin,()->signing.save(null,form));
        as(hr,()->{
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),CUTOVER)).get().extracting(AuthorityView::id).isEqualTo(id);
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),CUTOVER.plusDays(10))).isPresent();
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),CUTOVER.minusDays(1))).isEmpty();
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),CUTOVER.plusDays(11))).isEmpty();
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,null,CUTOVER)).isEmpty();return null;
        });
        var other=departments.saveAndFlush(new Department(unique(),"Other fictional office"));
        as(hr,()->{assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,other.getId(),CUTOVER)).isEmpty();return null;});
    }

    @ParameterizedTest @EnumSource(value=AuthorityType.class,names={"HR_CERTIFIER","MAYOR","VICE_MAYOR"})
    void lguWideAuthoritySupportsDepartmentOverride(AuthorityType type) {
        var role=type==AuthorityType.HR_CERTIFIER?RoleCode.HR:RoleCode.valueOf(type.name());
        var global=authority(account(role),null,CUTOVER,CUTOVER.plusDays(2));global.setAuthorityType(type);
        // Each test uses a distinct historical window for global scopes shared within the test schema.
        var date=CUTOVER.minusYears(type.ordinal()+10);global.setEffectiveFrom(date);global.setEffectiveTo(date.plusDays(2));
        var globalId=as(admin,()->signing.save(null,global));
        var scoped=authority(account(role),department.getId(),date,date.plusDays(2));scoped.setAuthorityType(type);
        var scopedId=as(admin,()->signing.save(null,scoped));
        as(hr,()->{
            assertThat(signing.resolve(type,null,date)).get().extracting(AuthorityView::id).isEqualTo(globalId);
            assertThat(signing.resolve(type,department.getId(),date)).get().extracting(AuthorityView::id).isEqualTo(scopedId);return null;
        });
    }

    @Test void authorityOverlapRejectedButAdjacentAndDifferentDepartmentsAllowed() {
        var head=account(RoleCode.DEPARTMENT_HEAD);
        as(admin,()->{
            signing.save(null,authority(head,department.getId(),CUTOVER,CUTOVER.plusDays(2)));
            assertThatThrownBy(()->signing.save(null,authority(head,department.getId(),CUTOVER.plusDays(2),null))).isInstanceOf(DataIntegrityViolationException.class);
            signing.save(null,authority(head,department.getId(),CUTOVER.plusDays(3),null));
            var other=departments.saveAndFlush(new Department(unique(),"Another office"));
            signing.save(null,authority(head,other.getId(),CUTOVER,null));return null;
        });
    }

    @Test void authorityEndDatesRemainQueryableAndChangesAreAudited() {
        var head=account(RoleCode.DEPARTMENT_HEAD);var form=authority(head,department.getId(),CUTOVER,null);
        var id=as(admin,()->signing.save(null,form));form.setVersion(0L);form.setEffectiveTo(CUTOVER.plusDays(2));
        as(admin,()->{
            signing.save(id,form);
            assertThat(signing.get(id).effectiveTo()).isEqualTo(CUTOVER.plusDays(2));
            assertThat(signing.list()).extracting(AuthorityView::id).contains(id);
            assertThatThrownBy(()->signing.save(id,form)).isInstanceOf(MasterDataConflictException.class);return null;
        });
        as(hr,()->{assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),CUTOVER)).isPresent();return null;});
        assertThat(events(id,"CREATED")).isEqualTo(1);assertThat(events(id,"SIGNING_AUTHORITY_CHANGED")).isEqualTo(1);
        assertThatThrownBy(()->jdbc.update("DELETE FROM signing_authorities WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void invalidAuthorityRoleScopeAndDatesAreRejected() {
        var form=authority(admin,null,LocalDate.now(),null);
        as(admin,()->{assertThatThrownBy(()->signing.save(null,form)).isInstanceOf(FoundationValidationException.class);return null;});
        form.setDepartmentId(department.getId());
        as(admin,()->{assertThatThrownBy(()->signing.save(null,form)).isInstanceOf(FoundationValidationException.class);return null;});
        form.setEffectiveTo(LocalDate.now().minusDays(1));
        as(admin,()->{assertThatThrownBy(()->signing.save(null,form)).isInstanceOf(FoundationValidationException.class);return null;});
    }

    @Test void futureAuthoritiesDoNotResolveEarlyAndRevokedRolesFailClosed() {
        var head=account(RoleCode.DEPARTMENT_HEAD);var date=LocalDate.now().plusDays(2);
        var id=as(admin,()->signing.save(null,authority(head,department.getId(),date,null)));
        as(hr,()->{
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),LocalDate.now())).isEmpty();
            assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),date)).isPresent();return null;
        });
        as(admin,()->{management.edit(head.getId(),edit(head,true,Set.of(RoleCode.EMPLOYEE)));return null;});
        as(hr,()->{assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),date)).isEmpty();return null;});
        as(admin,()->{assertThat(signing.get(id)).isNotNull();return null;});
    }

    @Test void concurrentAuthorityOverlapsHaveExactlyOneWinner() throws Exception {
        var head=account(RoleCode.DEPARTMENT_HEAD);var secondAdmin=account(RoleCode.SYSTEM_ADMIN);
        var form=authority(head,department.getId(),CUTOVER,null);
        Supplier<UUID> first=()->as(admin,()->{try{return signing.save(null,form);}catch(DataIntegrityViolationException expected){return null;}});
        Supplier<UUID> second=()->as(secondAdmin,()->{try{return signing.save(null,form);}catch(DataIntegrityViolationException expected){return null;}});
        assertThat(parallel(first,second).stream().filter(Objects::nonNull)).hasSize(1);
    }


    @Test void browserFormsCreateConfigurationOpeningsAndAdjustments() throws Exception {
        var type=typeForm();
        mvc.perform(post("/admin/leave-types/new").with(user(principal(admin))).with(csrf())
            .param("code",type.getCode()).param("name",type.getName()).param("active","true").param("creditBased","true"))
            .andExpect(redirectedUrl("/admin/leave-types"));
        var typeId=types.findByCode(type.getCode()).orElseThrow().getId();
        mvc.perform(get("/admin/leave-types/{id}/edit",typeId).with(user(principal(admin)))).andExpect(status().isOk())
            .andExpect(content().string(containsString("action=\"/admin/leave-types/"+typeId+"/edit\"")));
        mvc.perform(post("/admin/leave-types/{id}/edit",typeId).with(user(principal(admin))).with(csrf())
            .param("code",type.getCode()).param("name","Updated fictional leave").param("active","true").param("creditBased","true").param("version","0"))
            .andExpect(redirectedUrl("/admin/leave-types"));
        assertThat(types.findById(typeId).orElseThrow().getName()).isEqualTo("Updated fictional leave");
        var head=account(RoleCode.DEPARTMENT_HEAD);
        mvc.perform(post("/admin/signing-authorities/new").with(user(principal(admin))).with(csrf())
            .param("authorityType","DEPARTMENT_HEAD").param("userId",head.getId().toString())
            .param("departmentId",department.getId().toString()).param("effectiveFrom",CUTOVER.toString()).param("active","true"))
            .andExpect(redirectedUrl("/admin/signing-authorities"));
        var authorityId=jdbc.queryForObject("SELECT id FROM signing_authorities WHERE user_id=?",UUID.class,head.getId());
        mvc.perform(get("/admin/signing-authorities/{id}/edit",authorityId).with(user(principal(admin)))).andExpect(status().isOk())
            .andExpect(content().string(containsString("action=\"/admin/signing-authorities/"+authorityId+"/edit\"")));
        mvc.perform(post("/admin/signing-authorities/{id}/edit",authorityId).with(user(principal(admin))).with(csrf())
            .param("authorityType","DEPARTMENT_HEAD").param("userId",head.getId().toString()).param("departmentId",department.getId().toString())
            .param("effectiveFrom",CUTOVER.toString()).param("effectiveTo",CUTOVER.plusDays(1).toString()).param("active","true").param("version","0"))
            .andExpect(redirectedUrl("/admin/signing-authorities"));
        mvc.perform(post("/leave-credits/opening").with(user(principal(hr))).with(csrf())
            .param("employeeId",employee.getId().toString()).param("leaveTypeId",typeId.toString())
            .param("amount","15.250").param("effectiveDate",CUTOVER.toString()).param("source","VERIFIED_IMPORT")
            .param("reference",unique()).param("verified","true")).andExpect(status().is3xxRedirection());
        var id=accounts.findByEmployeeIdAndLeaveTypeId(employee.getId(),typeId).orElseThrow().getId();
        mvc.perform(post("/leave-credits/{id}/adjustments",id).with(user(principal(hr))).with(csrf())
            .param("type","ADJUSTMENT_DEBIT").param("amount","1.250").param("effectiveDate",CUTOVER.toString())
            .param("reference",unique()).param("remarks","Fictional correction")).andExpect(redirectedUrl("/leave-credits/"+id));
        mvc.perform(get("/leave-credits/{id}",id).with(user(principal(hr)))).andExpect(status().isOk())
            .andExpect(content().string(containsString("14.000"))).andExpect(content().string(containsString(hr.getUsername())));
    }

    @Test void invalidFormsReturnErrorsWithoutWrites() throws Exception {
        mvc.perform(post("/admin/leave-types/new").with(user(principal(admin))).with(csrf())
            .param("code","invalid code")).andExpect(status().isBadRequest());
        mvc.perform(post("/admin/signing-authorities/new").with(user(principal(admin))).with(csrf())
            .param("authorityType","DEPARTMENT_HEAD")).andExpect(status().isBadRequest());
        mvc.perform(post("/leave-credits/opening").with(user(principal(hr))).with(csrf())
            .param("amount","not-a-number")).andExpect(status().isBadRequest());
        var target=account(RoleCode.EMPLOYEE);
        mvc.perform(post("/accounts/{id}/edit",target.getId()).with(user(principal(admin))).with(csrf())
            .param("operatorPassword",PASSWORD).param("credentialsVersion","0")).andExpect(status().isBadRequest())
            .andExpect(content().string(not(containsString(PASSWORD))));
    }

    @Test void disabledOrInactiveAuthorityNeverResolves() {
        var head=account(RoleCode.DEPARTMENT_HEAD);var form=authority(head,department.getId(),CUTOVER,null);
        var id=as(admin,()->signing.save(null,form));
        as(admin,()->{management.edit(head.getId(),edit(head,false,Set.of(RoleCode.DEPARTMENT_HEAD)));return null;});
        as(hr,()->{assertThat(signing.resolve(AuthorityType.DEPARTMENT_HEAD,department.getId(),CUTOVER)).isEmpty();return null;});
        form.setVersion(0L);form.setActive(false);
        as(admin,()->{signing.save(id,form);return null;});
        assertThat(jdbc.queryForObject("SELECT active FROM signing_authorities WHERE id=?",Boolean.class,id)).isFalse();
    }

    @Test void configurationAuditFailureRollsBackAuthorityAndType() {
        var type=typeForm();
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT foundation_audit_failure CHECK (entity_type NOT IN ('SIGNING_AUTHORITY','LEAVE_TYPE')) NOT VALID");
        try {
            as(admin,()->{
                assertThatThrownBy(()->configuration.save(null,type)).isInstanceOf(DataIntegrityViolationException.class);
                assertThatThrownBy(()->signing.save(null,authority(account(RoleCode.DEPARTMENT_HEAD),department.getId(),CUTOVER,null)))
                    .isInstanceOf(DataIntegrityViolationException.class);return null;
            });
            assertThat(types.findByCode(type.getCode())).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM signing_authorities WHERE department_id=?",Long.class,department.getId())).isZero();
        } finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT foundation_audit_failure"); }
    }

    @Test void databaseSerializesOverlapsFromIndependentSqlWriters() throws Exception {
        var firstHead=account(RoleCode.DEPARTMENT_HEAD);var secondHead=account(RoleCode.DEPARTMENT_HEAD);
        Supplier<UUID> first=()->insertAuthority(firstHead);
        Supplier<UUID> second=()->insertAuthority(secondHead);
        assertThat(parallel(first,second).stream().filter(Objects::nonNull)).hasSize(1);
    }

    private UUID insertAuthority(UserAccount head) {
        UUID id=UUID.randomUUID();
        try {
            jdbc.update("INSERT INTO signing_authorities(id,authority_type,user_id,department_id,effective_from) VALUES (?,'DEPARTMENT_HEAD',?,?,?)",
                id,head.getId(),department.getId(),CUTOVER);
            return id;
        } catch(DataIntegrityViolationException conflict) { return null; }
    }

    @Test void futureDeductionReferencesAreUniqueAndLedgerIncludesAllTransactionTypes() {
        var id=as(hr,()->credits.initialize(opening("15.250")));
        UUID earning=UUID.randomUUID();String ref=unique();
        jdbc.update("INSERT INTO leave_transactions(id,leave_account_id,transaction_type,amount,effective_date,source,reference,created_by) VALUES (?,?,'ACCRUAL',1.250,?,'FICTIONAL_TEST',?,?)",
            earning,id,CUTOVER,unique(),hr.getId());
        jdbc.update("INSERT INTO leave_transactions(leave_account_id,transaction_type,amount,effective_date,source,reference,created_by) VALUES (?,'DEDUCTION',3.000,?,'LEAVE_APPLICATION',?,?)",
            id,CUTOVER,ref,hr.getId());
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_transactions(leave_account_id,transaction_type,amount,effective_date,source,reference,created_by) VALUES (?,'DEDUCTION',3.000,?,'LEAVE_APPLICATION',?,?)",
            id,CUTOVER,ref,hr.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(transactions.balance(id,CUTOVER)).isEqualByComparingTo("13.500");
    }

    @Test void databaseRejectsMismatchedOpeningAndCrossAccountCompensation() {
        var first=as(hr,()->credits.initialize(opening("1")));
        var sl=opening("2");sl.setLeaveTypeId(types.findByCode("SL").orElseThrow().getId());
        var second=as(hr,()->credits.initialize(sl));
        var original=transactions.findAllByLeaveAccountIdOrderByEffectiveDateAscCreatedAtAscIdAsc(first).getFirst().getId();
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_transactions(leave_account_id,transaction_type,amount,effective_date,source,reference,created_by) VALUES (?,'OPENING_BALANCE',9,?,'FICTIONAL_TEST',?,?)",
            first,CUTOVER,unique(),hr.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_transactions(leave_account_id,transaction_type,amount,effective_date,source,reference,created_by,compensates_id) VALUES (?,'ADJUSTMENT_DEBIT',1,?,'FICTIONAL_TEST',?,?,?)",
            second,CUTOVER,unique(),hr.getId(),original)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private UserAccount account(RoleCode role) {
        
        var a=new UserAccount(null,unique(),null,encoder.encode(PASSWORD));a.enable();users.saveAndFlush(a);
        userRoles.saveAndFlush(new UserRole(a,roles.findByCode(role).orElseThrow(),null));return a;
    }
    private List<String> roleCodes(UserAccount a) { return jdbc.queryForList("SELECT r.code FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=?",String.class,a.getId()); }
    private AccountPrincipal principal(UserAccount a) {
        var fresh=users.findById(a.getId()).orElseThrow();
        return new AccountPrincipal(a.getId(),a.getUsername(),roleCodes(a).stream().map(r->new SimpleGrantedAuthority("ROLE_"+r)).toList(),fresh.getCredentialsVersion(),fresh.isPasswordChangeRequired());
    }
    private <T> T as(UserAccount a,Supplier<T> operation) {
        var previous=SecurityContextHolder.getContext();var context=SecurityContextHolder.createEmptyContext();var p=principal(a);
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,p.getAuthorities()));SecurityContextHolder.setContext(context);
        try{return operation.get();}finally{SecurityContextHolder.setContext(previous);}
    }
    private OpeningBalanceForm opening(String amount) {
        var f=new OpeningBalanceForm();f.setEmployeeId(employee.getId());f.setLeaveTypeId(types.findByCode("VL").orElseThrow().getId());
        f.setAmount(new BigDecimal(amount));f.setEffectiveDate(CUTOVER);f.setSource("VERIFIED_IMPORT");f.setReference(unique());f.setRemarks("Fictional June 2026 source verification");f.setVerified(true);return f;
    }
    private AdjustmentForm adjustment(TransactionType type,String amount) {
        var f=new AdjustmentForm();f.setType(type);f.setAmount(new BigDecimal(amount));f.setEffectiveDate(CUTOVER.plusDays(1));f.setReference(unique());f.setRemarks("Fictional correction verified by HR");return f;
    }
    private LeaveTypeForm typeForm() { var f=new LeaveTypeForm();f.setCode("T"+UUID.randomUUID().toString().replace("-","").substring(0,20).toUpperCase(Locale.ROOT));f.setName("Fictional configurable leave");return f; }
    private AuthorityForm authority(UserAccount user,UUID dept,LocalDate from,LocalDate to) {
        var f=new AuthorityForm();f.setAuthorityType(AuthorityType.DEPARTMENT_HEAD);f.setUserId(user.getId());f.setDepartmentId(dept);f.setEffectiveFrom(from);f.setEffectiveTo(to);return f;
    }
    private AccountEditForm edit(UserAccount user,boolean enabled,Set<RoleCode> roles) {
        var f=new AccountEditForm();f.setEnabled(enabled);f.setRoles(roles);f.setCredentialsVersion(user.getCredentialsVersion());f.setOperatorPassword(PASSWORD);return f;
    }
    private long events(UUID id,String action) { return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action=?",Long.class,id,action); }
    private List<UUID> parallel(Supplier<UUID> first,Supplier<UUID> second) throws Exception {
        var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var a=executor.submit(()->{gate.await();return first.get();});var b=executor.submit(()->{gate.await();return second.get();});
            gate.countDown();return Arrays.asList(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        }
    }
    private static String unique() { return "fictional-"+UUID.randomUUID().toString().replace("-",""); }
}
