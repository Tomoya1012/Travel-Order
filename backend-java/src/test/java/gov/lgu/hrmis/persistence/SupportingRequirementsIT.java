package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties="hrmis.supporting.required-vl=OTHER_REQUIRED_SUPPORT")
class SupportingRequirementsIT extends SignedWorkflowIntegrationSupport {
    @Autowired SupportingDocumentService documents;
    UUID draft(){var f=new ApplicationForm();f.setLeaveTypeId(types.findByCode("VL").orElseThrow().getId());f.setStartDate(DAY);f.setEndDate(DAY);f.setDetailKind(DetailKind.WITHIN_PHILIPPINES);f.setLocation("Fictional destination");f.setCommutation(Commutation.NOT_REQUESTED);return as(applicant,()->applications.save(null,f));}
    UUID upload(UUID id){return as(applicant,()->documents.upload(id,UUID.randomUUID(),applications.get(id).getVersion(),"OTHER_REQUIRED_SUPPORT",null,png(),"fictional.png","image/png"));}
    @Test void missingConfiguredEvidenceBlocksBeforeSigning(){UUID id=draft();assertThat(as(applicant,()->documents.requirements(id,false))).containsExactly("OTHER_REQUIRED_SUPPORT");assertThat(as(applicant,()->applications.preview(id).blockers())).anyMatch(s->s.contains("Required supporting document missing"));assertThatThrownBy(()->resubmit(id)).isInstanceOf(FoundationValidationException.class);assertThat(count("leave_signing_challenges",id)).isZero();}
    @Test void requiredAcceptedEvidencePermitsFinalization(){UUID id=draft(),doc=upload(id);resubmit(id);recommend(id,HeadDecision.FOR_APPROVAL);decide(id,AuthorityDecision.APPROVE);assertThatThrownBy(()->finish(id)).isInstanceOf(FoundationValidationException.class);as(certifier,()->{documents.review(id,doc,"ACCEPTED","Fictional verification");return null;});finish(id);assertThat(state(id)).isEqualTo("FINALIZED");}
    @Test void returnedRevisionRequiresNewEvidence(){UUID id=draft();upload(id);resubmit(id);recommend(id,HeadDecision.RETURN_FOR_CORRECTION);assertThatThrownBy(()->resubmit(id)).isInstanceOf(FoundationValidationException.class);upload(id);resubmit(id);assertThat(as(applicant,()->applications.get(id).getRevision())).isEqualTo(1);}
    @Test void uploadedEvidenceDoesNotBypassRequiredAbroadLocation(){UUID id=draft();upload(id);as(applicant,()->{var f=ApplicationForm.from(applications.get(id));f.setDetailKind(DetailKind.ABROAD);f.setLocation(null);return applications.save(id,f);});assertThatThrownBy(()->resubmit(id)).isInstanceOf(FoundationValidationException.class).hasMessageContaining("location");assertThat(count("leave_signing_challenges",id)).isZero();}
}
