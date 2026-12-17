package gov.lgu.hrmis.organization;

import gov.lgu.hrmis.organization.department.DepartmentController;
import gov.lgu.hrmis.organization.department.DepartmentForm;
import gov.lgu.hrmis.organization.department.DepartmentService;
import gov.lgu.hrmis.organization.department.DepartmentView;
import gov.lgu.hrmis.organization.position.PositionController;
import gov.lgu.hrmis.organization.position.PositionForm;
import gov.lgu.hrmis.organization.position.PositionService;
import gov.lgu.hrmis.organization.position.PositionView;
import gov.lgu.hrmis.security.AccountAuthenticationService;
import gov.lgu.hrmis.security.AccountPrincipal;
import gov.lgu.hrmis.security.DatabaseAuthenticationProvider;
import gov.lgu.hrmis.security.SecurityConfiguration;
import gov.lgu.hrmis.security.SessionAccountService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest({DepartmentController.class, PositionController.class})
@Import({SecurityConfiguration.class, DatabaseAuthenticationProvider.class})
class OrganizationControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DepartmentService departments;

    @MockitoBean
    private PositionService positions;

    @MockitoBean
    private AccountAuthenticationService authentication;

    @MockitoBean
    private SessionAccountService sessions;

    @BeforeEach
    void administratorSession() {
        AccountPrincipal principal = principal("SYSTEM_ADMIN");
        TestSecurityContextHolder.setAuthentication(new UsernamePasswordAuthenticationToken(
                principal, "", principal.getAuthorities()));
        when(sessions.isCurrent(any(AccountPrincipal.class))).thenReturn(true);
    }

    @AfterEach
    void clearSession() {
        TestSecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMPLOYEE", "DEPARTMENT_HEAD", "HR", "MAYOR", "VICE_MAYOR"})
    void allOtherRolesAreDeniedMasterDataScreensAndWrites(String role) throws Exception {
        for (String base : List.of("/admin/departments", "/admin/positions")) {
            mvc.perform(get(base).with(user(principal(role))))
                    .andExpect(status().isForbidden());
            mvc.perform(get(base + "/new").with(user(principal(role))))
                    .andExpect(status().isForbidden());
            mvc.perform(post(base + "/new").with(user(principal(role))).with(csrf()))
                    .andExpect(status().isForbidden());
            mvc.perform(get(base + "/" + UUID.randomUUID() + "/edit").with(user(principal(role))))
                    .andExpect(status().isForbidden());
            mvc.perform(post(base + "/" + UUID.randomUUID() + "/edit")
                    .with(user(principal(role))).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(departments, positions);
    }

    @Test
    void writesRequireCsrfTokens() throws Exception {
        mvc.perform(post("/admin/departments/new").param("code", "TEST").param("name", "Fictional Office"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/positions/" + UUID.randomUUID() + "/edit")
                .param("title", "Fictional Officer").param("version", "0"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(departments, positions);
    }

    @Test
    void listsRenderEscapedMasterDataAndIncludeInactiveRecords() throws Exception {
        when(departments.list()).thenReturn(List.of(new DepartmentView(UUID.randomUUID(), "TEST",
                "<script>alert('example')</script>", false, 0L)));
        when(positions.list()).thenReturn(List.of(new PositionView(UUID.randomUUID(), "Fictional Officer", true, 0L)));

        mvc.perform(get("/admin/departments"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/departments/list"))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(containsString("Inactive")));
        mvc.perform(get("/admin/positions"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/positions/list"))
                .andExpect(content().string(containsString("Fictional Officer")));
    }

    @Test
    void newAndEditFormsRenderWithCsrfAndVersionFields() throws Exception {
        UUID departmentId = UUID.randomUUID();
        UUID positionId = UUID.randomUUID();
        when(departments.get(departmentId))
                .thenReturn(new DepartmentView(departmentId, "TEST", "Fictional Office", true, 7L));
        when(positions.get(positionId))
                .thenReturn(new PositionView(positionId, "Fictional Officer", false, 4L));

        for (String base : List.of("/admin/departments", "/admin/positions")) {
            mvc.perform(get(base + "/new"))
                    .andExpect(status().isOk())
                    .andExpect(model().attribute("editing", false))
                    .andExpect(content().string(containsString("name=\"_csrf\"")));
        }
        mvc.perform(get("/admin/departments/" + departmentId + "/edit"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("editing", true))
                .andExpect(content().string(containsString("name=\"version\" value=\"7\"")));
        mvc.perform(get("/admin/positions/" + positionId + "/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"version\" value=\"4\"")));
    }

    @Test
    void invalidFieldsReturn400WithoutCallingServices() throws Exception {
        mvc.perform(post("/admin/departments/new").with(csrf()).param("code", "  ").param("name", " "))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("departmentForm", "code", "name"));
        mvc.perform(post("/admin/positions/new").with(csrf()).param("title", "X".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("positionForm", "title"));
        mvc.perform(post("/admin/departments/" + UUID.randomUUID() + "/edit").with(csrf())
                .param("code", "TEST").param("name", "Fictional Office"))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("departmentForm", "version"));
        mvc.perform(post("/admin/positions/" + UUID.randomUUID() + "/edit").with(csrf())
                .param("title", "Fictional Officer").param("version", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("positionForm", "version"));
        verifyNoInteractions(departments, positions);
    }

    @Test
    void createsRedirectWithTrimmedValuesAndSuccessMessage() throws Exception {
        mvc.perform(post("/admin/departments/new").with(csrf())
                .param("code", "  TEST ").param("name", " Fictional Office ").param("active", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/departments"))
                .andExpect(flash().attribute("successMessage", "Department created."));
        var form = org.mockito.ArgumentCaptor.forClass(DepartmentForm.class);
        verify(departments).create(form.capture());
        assertThat(form.getValue().getCode()).isEqualTo("TEST");
        assertThat(form.getValue().getName()).isEqualTo("Fictional Office");
    }

    @Test
    void uncheckedActiveBoxDeactivatesPositionAndPreservesSubmittedVersion() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(post("/admin/positions/" + id + "/edit").with(csrf())
                .param("title", "Fictional Officer").param("_active", "on").param("version", "8"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/positions"));
        var form = org.mockito.ArgumentCaptor.forClass(PositionForm.class);
        verify(positions).update(eq(id), form.capture());
        assertThat(form.getValue().isActive()).isFalse();
        assertThat(form.getValue().getVersion()).isEqualTo(8L);
    }

    @Test
    void duplicateCodeAndConcurrentUniqueConflictReturnSafe409Forms() throws Exception {
        when(departments.create(any())).thenThrow(new MasterDataConflictException("A department already uses this code."));
        mvc.perform(post("/admin/departments/new").with(csrf()).param("code", "TEST").param("name", "Fictional Office"))
                .andExpect(status().isConflict())
                .andExpect(view().name("admin/departments/form"))
                .andExpect(model().attributeHasErrors("departmentForm"));

        doThrow(new DataIntegrityViolationException("internal database details")).when(departments).create(any());
        var response = mvc.perform(post("/admin/departments/new").with(csrf())
                .param("code", "TEST").param("name", "Fictional Office"))
                .andExpect(status().isConflict()).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("internal database details");
    }

    @Test
    void staleFormAndConcurrentUpdateReturn409WithoutReplacingSubmittedVersion() throws Exception {
        UUID departmentId = UUID.randomUUID();
        when(departments.update(eq(departmentId), any())).thenThrow(new MasterDataConflictException("Reload this department."));
        mvc.perform(post("/admin/departments/" + departmentId + "/edit").with(csrf())
                .param("code", "TEST").param("name", "Fictional Office").param("version", "1"))
                .andExpect(status().isConflict())
                .andExpect(view().name("admin/departments/form"))
                .andExpect(content().string(containsString("name=\"version\" value=\"1\"")));

        UUID positionId = UUID.randomUUID();
        when(positions.update(eq(positionId), any())).thenThrow(new OptimisticLockingFailureException("internal locking details"));
        var response = mvc.perform(post("/admin/positions/" + positionId + "/edit").with(csrf())
                .param("title", "Fictional Officer").param("version", "1"))
                .andExpect(status().isConflict())
                .andExpect(view().name("admin/positions/form"))
                .andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("internal locking details");
    }

    @Test
    void missingRecordReturns404() throws Exception {
        UUID id = UUID.randomUUID();
        when(departments.get(id)).thenThrow(new MasterDataNotFoundException("Department not found."));
        when(positions.update(eq(id), any())).thenThrow(new MasterDataNotFoundException("Position not found."));

        mvc.perform(get("/admin/departments/" + id + "/edit")).andExpect(status().isNotFound());
        mvc.perform(post("/admin/positions/" + id + "/edit").with(csrf())
                .param("title", "Fictional Officer").param("version", "0"))
                .andExpect(status().isNotFound());
    }

    private static AccountPrincipal principal(String role) {
        return new AccountPrincipal(UUID.randomUUID(), "fictional-admin",
                AuthorityUtils.createAuthorityList("ROLE_" + role));
    }
}
