package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.type.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.authority.*;
import gov.lgu.hrmis.organization.*;
import java.util.*;
import java.time.*;
import java.math.BigDecimal;
import java.io.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.dao.*;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(Form6DocumentIT.FixedTime.class)
class Form6DocumentIT extends WorkIntegrationSupport {
    @TestConfiguration static class FixedTime {
        @Bean @Primary Clock fixedBusinessClock() { return Clock.fixed(Instant.parse("2026-08-31T16:30:00Z"),ZoneId.of("Asia/Manila")); }
    }
    static final LocalDate DAY=LocalDate.of(2026,7,6);
    static final String PASSWORD="Fictional test password 2026!";
    @Autowired LeaveApplicationService app;
    @Autowired ApplicationSigningService applicantSigning;
    @Autowired ApplicationHistoryService history;
    @Autowired IntakeReadinessService readiness;
    @Autowired LeaveCreditService credits;
    @Autowired LeaveTypeRepository leaveTypes;
    @Autowired SigningAuthorityService authorities;
    @Autowired DepartmentHeadService heads;
    @Autowired DepartmentHeadSigningService signing;
    @Autowired MockMvc mvc;
    UserAccount applicant,head;
    UUID headAssignment;
    List<UUID> executiveAssignments=new ArrayList<>();

    @BeforeEach void intake() {
        employee.revise(employee.getEmployeeNo(),employee.getDepartment(),employee.getPosition(),"Example","Fictional",null,null,new BigDecimal("30000.00"),null,null,true);
        employees.saveAndFlush(employee);
        applicant=new UserAccount(employee,unique(),null,encoder.encode(PASSWORD));applicant.enable();users.saveAndFlush(applicant);
        userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.EMPLOYEE).orElseThrow(),null));
        head=account(RoleCode.DEPARTMENT_HEAD);
        headAssignment=authority(AuthorityType.DEPARTMENT_HEAD,head,employee.getDepartment().getId(),START,null);
        assign(standard(),START,null);
        var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(type());
        opening.setAmount(new BigDecimal("15.250"));opening.setEffectiveDate(LocalDate.of(2026,6,30));
        opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));
        as(hr,()->readiness.verify(employee.getId(),DAY.withDayOfMonth(1),LocalDate.of(2026,7,31),"Fictional verified coverage",true));
    }
    @AfterEach void retireExecutives() { for(UUID id:executiveAssignments)jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",id); }
    UUID type() { return leaveTypes.findByCode("VL").orElseThrow().getId(); }
    UUID authority(AuthorityType type,UserAccount user,UUID department,LocalDate from,LocalDate through) {
        var f=new AuthorityForm();f.setAuthorityType(type);f.setUserId(user.getId());f.setDepartmentId(department);f.setEffectiveFrom(from);f.setEffectiveTo(through);
        UUID id=as(admin,()->authorities.save(null,f));if(type!=AuthorityType.DEPARTMENT_HEAD)executiveAssignments.add(id);return id;
    }
    UUID executive(AuthorityType type) { return authority(type,account(RoleCode.valueOf(type.name())),employee.getDepartment().getId(),START,null); }
    ApplicationForm form() {
        var f=new ApplicationForm();f.setLeaveTypeId(type());f.setStartDate(DAY);f.setEndDate(DAY);
        f.setCommutation(Commutation.NOT_REQUESTED);f.setDetailKind(DetailKind.WITHIN_PHILIPPINES);f.setLocation("Fictional destination");return f;
    }
    UUID draft() { return as(applicant,()->app.save(null,form())); }
    UUID submitted() {
        UUID id=draft();resubmit(id);return id;
    }
    void resubmit(UUID id) { withCompleteIntakeRoute(()->as(applicant,()->applicantSigning.submit(id,applicantSigning.prepare(id,app.get(id).getVersion()),PASSWORD,png(),"image/png"))); }
    HeadActionForm action(UUID id,HeadDecision decision,String remarks) {
        var f=new HeadActionForm();f.setVersion(as(applicant,()->app.get(id).getVersion()));f.setDecision(decision);f.setRemarks(remarks);return f;
    }
    UUID token(UUID id,HeadDecision decision) { return as(head,()->signing.prepare(id,action(id,decision,"Fictional recommendation reason"))); }
    UUID commit(UUID id,UUID token) { return as(head,()->signing.commit(id,token,PASSWORD,png(),"image/png")); }
    int signatureSequence;
    byte[] png() {
        try { var image=new BufferedImage(600,200,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
            g.setColor(Color.WHITE);g.fillRect(0,0,600,200);g.setColor(Color.BLACK);g.drawLine(40,40+(++signatureSequence%60),250,120);g.drawLine(250,120,430,55);g.dispose();
            var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
        } catch(IOException e) { throw new IllegalStateException(e); }
    }
    long count(String table,UUID id) { return jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE application_id=?",Long.class,id); }
    List<String> ledger() { return jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_transactions t ORDER BY id",String.class); }
    ApplicationStatus statusOf(UUID id) { return as(applicant,()->app.get(id).getStatus()); }

    @Autowired ApprovingAuthorityService executives;
    @Autowired ApprovingAuthoritySigningService decisions;
    UserAccount executiveUser;
    UUID executiveAssignment;
    UUID routed(AuthorityType type,HeadDecision recommendation) {
        executiveAssignment=executive(type);
        executiveUser=users.findById(jdbc.queryForObject("SELECT user_id FROM signing_authorities WHERE id=?",UUID.class,executiveAssignment)).orElseThrow();
        UUID id=submitted();commit(id,token(id,recommendation));return id;
    }
    UUID routed() { return routed(AuthorityType.MAYOR,HeadDecision.FOR_APPROVAL); }
    UUID certifier(UUID department) { return authority(AuthorityType.HR_CERTIFIER,account(RoleCode.HR),department,START,null); }
    AuthorityDecisionForm decision(UUID id,AuthorityDecision value) {
        var f=new AuthorityDecisionForm();f.setVersion(as(applicant,()->app.get(id).getVersion()));f.setDecision(value);f.setRemarks("Fictional decision reason");

        return f;
    }
    UUID decisionToken(UUID id,AuthorityDecision value) { return as(executiveUser,()->decisions.prepare(id,decision(id,value))); }

    @Autowired HrCertificationService certification;
    @Autowired HrCertificationSigningService hrSigning;
    @Autowired gov.lgu.hrmis.work.calendar.OfficialCalendarService calendar;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired LeaveAccountRepository accountRepository;
    UserAccount hrUser;UUID hrAssignment;
    List<UUID> holidayIds=new ArrayList<>();
    @AfterEach void retireHolidays(){for(UUID id:holidayIds)jdbc.update("UPDATE official_calendar_days SET active=false WHERE id=?",id);}
    UUID approved() {
        UUID id=routed();hrUser=account(RoleCode.HR);
        hrAssignment=authority(AuthorityType.HR_CERTIFIER,hrUser,employee.getDepartment().getId(),START,null);
        as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.APPROVE),PASSWORD,png(),"image/png"));return id;
    }
    UUID anotherApproved() {
        UUID id=submitted();commit(id,token(id,HeadDecision.FOR_APPROVAL));
        as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.APPROVE),PASSWORD,png(),"image/png"));return id;
    }
    UUID hrToken(UUID id){return as(hrUser,()->hrSigning.prepare(id,certification.get(id).getVersion()));}
    UUID finish(UUID id,UUID token){return as(hrUser,()->hrSigning.commit(id,token,PASSWORD,png(),"image/png"));}
    UUID accountId(){return accountRepository.findByEmployeeIdAndLeaveTypeId(employee.getId(),type()).orElseThrow().getId();}
    long deductions(UUID id){return jdbc.queryForObject("SELECT count(*) FROM leave_transactions WHERE source='HR_FINALIZATION' AND reference=?",Long.class,id.toString());}
    void pendingHr(UUID id){
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_HR_CERTIFICATION);
        assertThat(deductions(id)).isZero();assertThat(count("leave_hr_certifications",id)).isZero();
        assertThat(count("leave_application_events",id)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='HR_CERTIFIED_FINALIZED'",Long.class,id)).isZero();
    }
    void adjust(String value,boolean debit) {
        var f=new gov.lgu.hrmis.leave.transaction.AdjustmentForm();f.setType(debit?gov.lgu.hrmis.leave.transaction.TransactionType.ADJUSTMENT_DEBIT:gov.lgu.hrmis.leave.transaction.TransactionType.ADJUSTMENT_CREDIT);
        f.setAmount(new BigDecimal(value));f.setEffectiveDate(LocalDate.of(2026,9,1));f.setReference(unique());f.setRemarks("Fictional adjustment");
        as(hr,()->credits.adjust(accountId(),f));
    }
    void newSchedule(gov.lgu.hrmis.work.schedule.ScheduleForm f) {
        jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());assign(f,START,null);
    }
    void holiday(LocalDate date) {
        var f=new gov.lgu.hrmis.work.calendar.CalendarDayForm();f.setDate(date);f.setName("Fictional holiday");f.setType(gov.lgu.hrmis.work.calendar.CalendarDayType.REGULAR_HOLIDAY);
        f.setSourceReference(unique());f.setAnnouncedOn(DAY.minusDays(14));holidayIds.add(as(admin,()->calendar.save(null,f)));
    }
    void renew(){as(hr,()->readiness.verify(employee.getId(),DAY.withDayOfMonth(1),LocalDate.of(2026,7,31),unique(),true));}


    @Autowired Form6DocumentService documents;
    @Autowired Form6PdfRenderer renderer;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    UUID finalized(){UUID id=approved();finish(id,hrToken(id));return id;}
    Form6DocumentService.Document generate(UUID id){return as(applicant,()->documents.generate(id,false));}
    String text(byte[] content)throws Exception{try(var pdf=org.apache.pdfbox.Loader.loadPDF(content)){return new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);}}
    String evidence(UUID id){return jdbc.queryForObject("SELECT evidence::text FROM leave_form6_documents WHERE application_id=?",String.class,id);}
    Map<String,Object> signatureBytes(UUID id){return jdbc.queryForMap("""
        SELECT p.png AS applicant,d.png AS head,a.png AS authority,h.png AS hr FROM leave_hr_certifications h
        JOIN leave_applicant_signatures p ON p.application_id=h.application_id AND p.revision=h.revision
        JOIN leave_head_actions d ON d.application_id=h.application_id AND d.revision=h.revision
        JOIN leave_authority_decisions a ON a.application_id=h.application_id AND a.revision=h.revision WHERE h.application_id=?
        """,id);}

    @Test void finalizedPdfPreservesEvidenceSignaturesAndMetadata()throws Exception {
        UUID id=finalized();var before=ledger();var document=generate(id);String output=text(document.content());
        assertThat(output).contains("Civil Service Form No. 6","Revised 2020","APPLICATION FOR LEAVE","Example","Fictional","30000.0","2026-07-06","15.25","14.25","1.0","7.A CERTIFICATION","7.B RECOMMENDATION","7.C APPROVED FOR","7.D DISAPPROVED","FORM 6 - FINALIZED EVIDENCE APPENDIX");
        assertThat(output).contains("not recorded","Not recorded","not a PKI-signed document");
        assertThat(document.sha256()).isEqualTo(SignatureImage.hash(document.content()));
        var row=jdbc.queryForMap("SELECT document_version,renderer_version,evidence_sha256,evidence,generated_by,certification_id FROM leave_form6_documents WHERE application_id=?",id);
        assertThat(row.get("document_version")).isEqualTo(1);assertThat(row.get("renderer_version")).isEqualTo(Form6PdfRenderer.VERSION);assertThat(row.get("generated_by")).isEqualTo(applicant.getId());
        assertThat(jdbc.queryForObject("SELECT evidence_sha256=encode(sha256(convert_to(evidence::text,'UTF8')),'hex') FROM leave_form6_documents WHERE application_id=?",Boolean.class,id)).isTrue();
        var saved=json.readTree(evidence(id));for(String stage:List.of("applicant","head","authority","hr")){assertThat(output).contains(saved.path(stage).path("id").asText(),saved.path(stage).path("sha256").asText());}
        try(var pdf=org.apache.pdfbox.Loader.loadPDF(document.content())){
            assertThat(pdf.getNumberOfPages()).isGreaterThanOrEqualTo(2);var page=pdf.getPage(0);
            assertThat(page.getMediaBox().getWidth()).isEqualTo(612);assertThat(page.getMediaBox().getHeight()).isEqualTo(936);
            var originals=signatureBytes(id).values().stream().map(value->{try{return ImageIO.read(new ByteArrayInputStream((byte[])value));}catch(IOException ex){throw new UncheckedIOException(ex);}}).toList();
            int images=0;for(var name:page.getResources().getXObjectNames())if(page.getResources().getXObject(name) instanceof org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject image){
                assertThat(image.getWidth()).isEqualTo(600);assertThat(image.getHeight()).isEqualTo(200);
                int[] pixels=image.getImage().getRGB(0,0,600,200,null,0,600);
                assertThat(originals.stream().filter(original->Arrays.equals(pixels,original.getRGB(0,0,600,200,null,0,600))).count()).isEqualTo(1);images++;
            }
            assertThat(images).isEqualTo(4);assertThat(pdf.getDocumentInformation().getCreator()).isEqualTo(Form6PdfRenderer.VERSION);
            var directory=java.nio.file.Path.of("target/form6-review");java.nio.file.Files.createDirectories(directory);
            java.nio.file.Files.write(directory.resolve("fictional-form6.pdf"),document.content());
            ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(0,100),"png",directory.resolve("fictional-form6.png").toFile());
        }
        assertThat(ledger()).isEqualTo(before);assertThat(deductions(id)).isEqualTo(1);assertThat(statusOf(id)).isEqualTo(ApplicationStatus.FINALIZED);
    }
    @Test void repeatedEmployeeAndHrGenerationReturnsStoredImmutableBytes(){
        UUID id=finalized();var first=generate(id);var second=as(hrUser,()->documents.generate(id,true));var third=generate(id);
        for(var d:List.of(second,third)){assertThat(d.id()).isEqualTo(first.id());assertThat(d.generatedAt()).isEqualTo(first.generatedAt());assertThat(d.sha256()).isEqualTo(first.sha256());assertThat(d.content()).isEqualTo(first.content());}
        byte[] copy=first.content();copy[0]=0;assertThat(first.content()[0]).isEqualTo((byte)'%');
        assertThat(count("leave_form6_documents",id)).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='FORM6_GENERATED'",Integer.class,id)).isEqualTo(1);
    }
    @Test void concurrentEmployeeAndHrGenerationStoresOneDocument()throws Exception {
        UUID id=finalized();var result=parallel(()->generate(id).id(),()->as(hrUser,()->documents.generate(id,true)).id());
        assertThat(result.getFirst()).isEqualTo(result.get(1));assertThat(count("leave_form6_documents",id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='FORM6_GENERATED'",Integer.class,id)).isEqualTo(1);
    }
    @Test void generationAfterMutableDataChangesStillUsesHistoricalFacts()throws Exception {
        UUID id=finalized();String oldName=employee.getFirstName();String oldHead=head.getUsername();String oldHr=hrUser.getUsername();
        jdbc.update("UPDATE employees SET first_name='UNRECORDED_CHANGED_NAME',salary=999999 WHERE id=?",employee.getId());
        jdbc.update("UPDATE departments SET name='UNRECORDED_DEPARTMENT' WHERE id=?",employee.getDepartment().getId());
        jdbc.update("UPDATE positions SET title='UNRECORDED_POSITION' WHERE id=?",employee.getPosition().getId());
        jdbc.update("UPDATE user_accounts SET username=? WHERE id=?","changed-head-"+UUID.randomUUID(),head.getId());
        jdbc.update("UPDATE signing_authorities SET active=false WHERE id IN (?,?,?)",headAssignment,executiveAssignment,hrAssignment);
        newSchedule(compressed());holiday(DAY.plusDays(1));adjust("0.250",false);
        var document=generate(id);String output=text(document.content());
        assertThat(output).contains(oldName,oldHead,oldHr,"30000.0","14.25").doesNotContain("UNRECORDED_CHANGED_NAME","UNRECORDED_DEPARTMENT","UNRECORDED_POSITION","999999");
        assertThat(as(hrUser,()->documents.read(id,true)).content()).isEqualTo(document.content());
    }
    @Test void storedPdfNeverRendersAgainAfterLaterChanges()throws Exception {
        UUID id=finalized();var first=generate(id);String originalEvidence=evidence(id);
        jdbc.update("UPDATE employees SET last_name='Later fictional change' WHERE id=?",employee.getId());newSchedule(compressed());adjust("0.250",true);
        assertThat(generate(id).content()).isEqualTo(first.content());assertThat(evidence(id)).isEqualTo(originalEvidence);
    }
    @ParameterizedTest @ValueSource(strings={"draft","submitted","department-return","authority","disapproved","hr"})
    void nonFinalizedApplicationsCannotGenerateOrRead(String stage){
        UUID id;
        switch(stage){
            case "draft" -> id=draft();
            case "submitted" -> id=submitted();
            case "department-return" -> {id=submitted();commit(id,token(id,HeadDecision.RETURN_FOR_CORRECTION));}
            case "authority" -> id=routed();
            case "disapproved" -> {id=routed();as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.DISAPPROVE),PASSWORD,png(),"image/png"));}
            default -> id=approved();
        }
        var before=ledger();assertThatThrownBy(()->generate(id)).isInstanceOf(MasterDataConflictException.class);
        as(applicant,()->{assertThatThrownBy(()->documents.read(id,false)).isInstanceOf(MasterDataConflictException.class);return null;});
        assertThat(count("leave_form6_documents",id)).isZero();assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"EMPLOYEE","HR","SYSTEM_ADMIN","DEPARTMENT_HEAD","MAYOR","VICE_MAYOR"})
    void unrelatedActorsCannotReadGenerateOrDownload(RoleCode role)throws Exception {
        UUID id=finalized();generate(id);var outsider=account(role);boolean hrAccess=role==RoleCode.HR;
        as(outsider,()->{assertThatThrownBy(()->documents.generate(id,hrAccess)).isInstanceOfAny(AccessDeniedException.class,MasterDataNotFoundException.class);
            assertThatThrownBy(()->documents.read(id,hrAccess)).isInstanceOfAny(AccessDeniedException.class,MasterDataNotFoundException.class);return null;});
        String base=(hrAccess?"/hr-certification/leave/":"/my/leave/")+id+"/form6";
        for(String suffix:List.of("","/pdf","/download"))mvc.perform(get(base+suffix).with(user(principal(outsider)))).andExpect(status().is4xxClientError());
        mvc.perform(post(base).with(user(principal(outsider))).with(csrf())).andExpect(status().is4xxClientError());assertThat(count("leave_form6_documents",id)).isEqualTo(1);
    }
    @Test void disabledOwnerAndRoleRevokedHrLoseAccess(){
        UUID id=finalized();generate(id);jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=?",applicant.getId());
        assertThatThrownBy(()->generate(id)).isInstanceOf(AccessDeniedException.class);
        jdbc.update("DELETE FROM user_roles WHERE user_id=?",hrUser.getId());
        as(hrUser,()->{assertThatThrownBy(()->documents.read(id,true)).isInstanceOf(AccessDeniedException.class);return null;});
    }
    @Test void forgedApplicationIdCannotExposeAnotherDocument(){
        UUID id=finalized();generate(id);assertThatThrownBy(()->generate(UUID.randomUUID())).isInstanceOf(MasterDataNotFoundException.class);
        assertThat(count("leave_form6_documents",id)).isEqualTo(1);
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void ownerAndRoutedHrScreensCsrfInlineDownloadAndForgedFields(boolean hrAccess)throws Exception {
        UUID id=finalized();var userAccount=hrAccess?hrUser:applicant;String base=(hrAccess?"/hr-certification/leave/":"/my/leave/")+id+"/form6";
        mvc.perform(get(base).with(user(principal(userAccount)))).andExpect(status().isOk()).andExpect(content().string(containsString("Generate finalized Form 6")));
        mvc.perform(get(base+"/pdf").with(user(principal(userAccount)))).andExpect(status().isNotFound());
        mvc.perform(post(base).with(user(principal(userAccount)))).andExpect(status().isForbidden());
        mvc.perform(post(base).with(user(principal(userAccount))).with(csrf()).param("generatedBy",admin.getId().toString()).param("documentVersion","999").param("content","forged"))
            .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl(base));
        var saved=as(userAccount,()->documents.read(id,hrAccess));
        mvc.perform(get(base).with(user(principal(userAccount)))).andExpect(status().isOk()).andExpect(content().string(containsString("View / print PDF"))).andExpect(header().string("Cache-Control","no-store"));
        for(String suffix:List.of("/pdf","/download"))mvc.perform(get(base+suffix).with(user(principal(userAccount))))
            .andExpect(status().isOk()).andExpect(content().contentType("application/pdf")).andExpect(content().bytes(saved.content()))
            .andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-SHA256",saved.sha256()))
            .andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.startsWith(suffix.equals("/pdf")?"inline":"attachment")));
        assertThat(jdbc.queryForObject("SELECT generated_by FROM leave_form6_documents WHERE application_id=?",UUID.class,id)).isEqualTo(userAccount.getId());
    }
    @Test void immutableDatabaseRecordRejectsUpdateDeleteTruncateAndDuplicate(){
        UUID id=finalized();generate(id);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_form6_documents SET renderer_version='tampered' WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("DELETE FROM leave_form6_documents WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.execute("TRUNCATE leave_form6_documents")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_form6_documents SELECT gen_random_uuid(),application_id,revision,certification_id,document_type,document_version,renderer_version,generated_at,generated_by,evidence,evidence_sha256,content,content_sha256 FROM leave_form6_documents WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void auditFailureRollsBackDocumentAndRetryCanGenerate(){
        UUID id=finalized();var before=ledger();jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT form6_test_failure CHECK(action<>'FORM6_GENERATED') NOT VALID");
        try{assertThatThrownBy(()->generate(id)).isInstanceOf(DataIntegrityViolationException.class);}finally{jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT form6_test_failure");}
        assertThat(count("leave_form6_documents",id)).isZero();assertThat(ledger()).isEqualTo(before);generate(id);assertThat(count("leave_form6_documents",id)).isEqualTo(1);
    }
    @Test void rendererRejectsMismatchedSignatureEvidence()throws Exception {
        UUID id=finalized();var document=generate(id);var signatures=signatureBytes(id);signatures.put("hr",new byte[]{1,2,3});
        assertThatThrownBy(()->renderer.render(json.readTree(evidence(id)),signatures,document.generatedAt())).isInstanceOf(FoundationValidationException.class);
        assertThat(generate(id).content()).isEqualTo(document.content());
    }
    @Test void unicodeAndLongHistoricalTextIsCompleteInPaginatedAppendix()throws Exception {
        UUID id=finalized();var saved=generate(id);var facts=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(evidence(id));
        var submission=(com.fasterxml.jackson.databind.node.ObjectNode)facts.path("submission");
        submission.put("first_name_snapshot","José Niño Peña");submission.put("remarks","Fictional lengthy remarks ".repeat(100)+"END_OF_LONG_REMARKS");
        byte[] output=renderer.render(facts,signatureBytes(id),saved.generatedAt());String rendered=text(output);
        assertThat(rendered).contains("José Niño Peña","END_OF_LONG_REMARKS");
        try(var pdf=org.apache.pdfbox.Loader.loadPDF(output)){assertThat(pdf.getNumberOfPages()).isGreaterThan(2);}
    }
    @Test void unsupportedHistoricalGlyphFailsWithoutSavingDocument(){
        jdbc.update("UPDATE employees SET first_name=? WHERE id=?","Fictional "+new String(Character.toChars(0x1F600)),employee.getId());
        UUID id=finalized();var before=ledger();assertThatThrownBy(()->generate(id)).isInstanceOf(FoundationValidationException.class);
        assertThat(count("leave_form6_documents",id)).isZero();assertThat(ledger()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='FORM6_GENERATED'",Integer.class,id)).isZero();
    }
    @Test void storageFailureRollsBackAndLeavesFinalizationUntouched(){
        UUID id=finalized();var before=ledger();jdbc.execute("ALTER TABLE leave_form6_documents ADD CONSTRAINT form6_storage_failure CHECK(false) NOT VALID");
        try{assertThatThrownBy(()->generate(id)).isInstanceOf(DataIntegrityViolationException.class);}finally{jdbc.execute("ALTER TABLE leave_form6_documents DROP CONSTRAINT form6_storage_failure");}
        assertThat(count("leave_form6_documents",id)).isZero();assertThat(statusOf(id)).isEqualTo(ApplicationStatus.FINALIZED);assertThat(ledger()).isEqualTo(before);
        generate(id);assertThat(count("leave_form6_documents",id)).isEqualTo(1);
    }
}
