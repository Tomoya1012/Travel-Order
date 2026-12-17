package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import java.util.*;
import java.sql.Timestamp;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=18","spring.jpa.hibernate.ddl-auto=none"})
class HrCompletenessMigrationIT extends SignedWorkflowIntegrationSupport {
    @Autowired Flyway flyway;@Autowired ObjectMapper json;@Autowired Form6PdfRenderer renderer;@Autowired Form6DocumentService documents;
    @Test void populatedV18UpgradePreservesLegacyFactsAndStoredPdf()throws Exception{
        UUID id=legacy().approved("VL",DAY);legacy().finish(id);
        var e=json.createObjectNode();e.set("submission",json.readTree(jdbc.queryForObject("SELECT facts::text FROM leave_submission_revisions WHERE application_id=?",String.class,id)));
        var signatures=new HashMap<String,Object>();
        for(var entry:Map.of("applicant","leave_applicant_signatures","head","leave_head_actions","authority","leave_authority_decisions","hr","leave_hr_certifications").entrySet()){
            e.set(entry.getKey(),json.readTree(jdbc.queryForObject("SELECT (to_jsonb(t)-'png')::text FROM "+entry.getValue()+" t WHERE application_id=?",String.class,id)));
            signatures.put(entry.getKey(),jdbc.queryForObject("SELECT png FROM "+entry.getValue()+" WHERE application_id=?",byte[].class,id));
        }
        e.set("routes",json.readTree(jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(r) ORDER BY stage)::text FROM leave_application_routes r WHERE application_id=?",String.class,id)));
        byte[] bytes=renderer.render(e,signatures,clock.instant());String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        jdbc.update("""
            INSERT INTO leave_form6_documents VALUES(?,?,0,?,'CSC_FORM_6',1,'FICTIONAL_V18_FIXTURE',?,?,?::jsonb,
            encode(sha256(convert_to((?::jsonb)::text,'UTF8')),'hex'),?,?)
            """,UUID.randomUUID(),id,UUID.fromString(e.path("hr").path("id").asText()),Timestamp.from(clock.instant()),applicant.getId(),e.toString(),e.toString(),bytes,hash);
        var before=new LinkedHashMap<String,List<String>>();for(String table:List.of("leave_applications","leave_submission_revisions","leave_applicant_signatures","leave_head_actions","leave_authority_decisions","leave_hr_certifications","leave_application_events","leave_transactions","leave_form6_documents"))before.put(table,rows(table));
        var upgrade=Flyway.configure().configuration(flyway.getConfiguration()).target("19").load();upgrade.migrate();upgrade.validate();
        assertThat(upgrade.info().current().getVersion().toString()).isEqualTo("19");before.forEach((table,values)->assertThat(rows(table)).as(table).isEqualTo(values));
        assertThat(count("leave_form6_prospective_facts",id)).isZero();assertThat(count("leave_supporting_manifests",id)).isZero();
        assertThat(jdbc.queryForObject("SELECT content FROM leave_form6_documents WHERE application_id=?",byte[].class,id)).isEqualTo(bytes);
        assertThat(jdbc.queryForObject("SELECT content_sha256 FROM leave_form6_documents WHERE application_id=?",String.class,id)).isEqualTo(hash);
    }
}
