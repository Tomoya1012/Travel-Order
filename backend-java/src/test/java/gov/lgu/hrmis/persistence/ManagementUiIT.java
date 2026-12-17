package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.web.DashboardService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class ManagementUiIT extends SignedWorkflowIntegrationSupport {
    @Autowired MockMvc mvc;
    @Autowired DashboardService dashboard;

    String render(String path,UserAccount actor,String name) throws Exception {
        var request=get(path);if(actor!=null)request.with(user(principal(actor)));
        String html=mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("HRMIS Leave Management System","/css/app.css","/js/app-shell.js");
        String folder=System.getenv("HRMIS_UI_EVIDENCE");
        if(folder!=null){Files.createDirectories(Path.of(folder));Files.writeString(Path.of(folder,name+".html"),html);}
        return html;
    }

    @Test void dashboardsUseActorScopedQueuesAndRoleNavigation() throws Exception {
        String login=render("/login",null,"login");assertThat(login).contains("data-password-toggle","Contact HR or System Admin");
        String employee=render("/",applicant,"employee");assertThat(employee).contains("VL balance","Drafts","Returned applications").doesNotContain("Approval queue","Configuration problems","Office / Head configuration");
        UUID id=submitted();
        String headPage=render("/",head,"head-dashboard");assertThat(headPage).contains("Department review queue").doesNotContain("Approval queue","Leave balances");
        render("/department-head/leave",head,"head-queue");
        recommend(id,HeadDecision.FOR_APPROVAL);
        assertThat(render("/",mayor,"mayor-dashboard")).contains("Approval queue").doesNotContain("Apply for leave","Certification / finalization");
        render("/approving-authority/leave",mayor,"mayor-queue");
        String mayorPage=render("/approving-authority/leave/"+id,mayor,"mayor-review");
        assertThat(mayorPage).contains("Supporting document status","Section 7.C is derived").doesNotContain("name=\"daysWithPay\"","name=\"daysWithoutPay\"","name=\"deduction\"");
        decide(id,AuthorityDecision.APPROVE);
        assertThat(render("/",certifier,"hr-dashboard")).contains("Supporting document review","Certification / finalization","Configuration problems");
        render("/hr-certification/leave",certifier,"hr-queue");
        assertThat(render("/hr-certification/leave/"+id,certifier,"hr-review")).contains("These values are read-only");
        assertThat(render("/",admin,"admin-dashboard")).contains("Accounts","Office / Head configuration","System configuration").doesNotContain("VL balance");
        var otherMayor=account(gov.lgu.hrmis.identity.entity.RoleCode.MAYOR);
        mvc.perform(get("/approving-authority/leave/"+id).with(user(principal(otherMayor)))).andExpect(status().isNotFound());
        mvc.perform(get("/hr-certification/leave").with(user(principal(applicant)))).andExpect(status().isForbidden());
        mvc.perform(get("/my/leave").with(user(principal(mayor)))).andExpect(status().isForbidden());
    }

    @Test void groupedFormPreservesBindingAndPublicAssetsStayNarrow() throws Exception {
        String form=render("/my/leave/new",applicant,"leave-form");
        assertThat(form).contains("1. Leave type","2. Dates","3. Leave details","4. Commutation","5. Supporting documents","6. Preview and sign");
        for(String field:List.of("leaveTypeId","startDate","endDate","detailKind","location","illness","commutation","partialDate","partialFraction","remarks","version"))assertThat(form).contains("name=\""+field+"\"");
        mvc.perform(post("/my/leave/new").with(user(principal(applicant))).with(csrf())
                .param("leaveTypeId",types.findByCode("VL").orElseThrow().getId().toString())
                .param("startDate",DAY.toString()).param("endDate",DAY.toString())
                .param("detailKind","ABROAD").param("location","Fictional destination").param("commutation","REQUESTED"))
                .andExpect(status().is3xxRedirection());
        var saved=as(applicant,()->applications.list().getFirst());
        assertThat(saved.getDetailKind()).isEqualTo(DetailKind.ABROAD);assertThat(saved.getCommutation()).isEqualTo(Commutation.REQUESTED);
        render("/my/leave",applicant,"applications");render("/my/leave/"+saved.getId(),applicant,"leave-preview");
        mvc.perform(get("/images/lgu-logo-placeholder.png")).andExpect(status().isOk());
        mvc.perform(get("/js/app-shell.js")).andExpect(status().isOk());
        mvc.perform(get("/js/leave-options.js")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/monitor").with(user(principal(admin)))).andExpect(status().isForbidden());
    }

    @Test void logoutCreatesCredentialFreeAuditAndInvalidatesSession() throws Exception {
        mvc.perform(post("/logout").with(user(principal(applicant))).with(csrf())).andExpect(redirectedUrl("/login?logout"));
        var events=jdbc.queryForList("SELECT actor_user_id,before_data,after_data FROM audit_logs WHERE action='LOGOUT_SUCCESS' AND actor_user_id=?",applicant.getId());
        assertThat(events).hasSize(1);assertThat(events.getFirst().get("before_data")).isNull();assertThat(events.getFirst().get("after_data")).isNull();
    }

    @Test void monitorProjectionExcludesSensitiveDataAndLimitsRows() throws Exception {
        for(int i=0;i<105;i++)jdbc.update("INSERT INTO audit_logs(actor_user_id,entity_type,action,after_data,user_agent) VALUES(?,'USER_ACCOUNT','LOGIN_FAILURE','{\"password\":\"PRIVATE_SENTINEL\",\"csrf\":\"PRIVATE_SENTINEL\"}'::jsonb,'PRIVATE_SENTINEL')",applicant.getId());
        String sql=Files.readString(Path.of("ops/monitor/activity.sql"));
        // The same display SELECT executes against this test class's disposable schema.
        String query=sql.substring(sql.indexOf("WITH recent AS"),sql.lastIndexOf("ROLLBACK;"));
        String result=jdbc.queryForObject(query,String.class);
        var rows=fixtureJson.readTree(result);assertThat(rows.size()).isEqualTo(100);
        assertThat(result).doesNotContain("PRIVATE_SENTINEL","after_data","ip_address","user_agent","password","csrf");
        assertThat(rows.get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("id","time","username","role","action","application","decision","category");
    }

    @Test void monitorRejectsOwnerAndAllowsOnlyRestrictedReadRole() throws Exception {
        String guard=Files.readString(Path.of("ops/monitor/privilege.sql"));
        assertThat(jdbc.queryForObject(guard,Boolean.class)).isFalse();
        String role="monitor_test_"+UUID.randomUUID().toString().replace("-","");
        try(var connection=Objects.requireNonNull(jdbc.getDataSource()).getConnection();var statement=connection.createStatement()) {
            statement.execute("CREATE ROLE "+role+" NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS");
            try {
                statement.execute("SET ROLE "+role);
                try(var result=statement.executeQuery(guard)){assertThat(result.next()).isTrue();assertThat(result.getBoolean(1)).isTrue();}
                statement.execute("RESET ROLE");
            } finally {statement.execute("RESET ROLE");statement.execute("DROP ROLE "+role);}
        }
    }
}
