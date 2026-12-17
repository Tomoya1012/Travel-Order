package gov.lgu.hrmis.leave.application;
import jakarta.validation.Valid;
import java.util.*; import org.springframework.stereotype.Controller; import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.WebDataBinder; import org.springframework.web.bind.annotation.*;
import org.springframework.validation.BindingResult; import org.springframework.ui.Model;
import org.springframework.http.*; import org.springframework.web.multipart.MultipartFile;
@Controller @RequestMapping("/my/leave") @PreAuthorize("hasRole('EMPLOYEE')")
public class LeaveApplicationController {
 private final LeaveApplicationService applications; private final ApplicationSigningService signing; private final ApplicationHistoryService history;
 @org.springframework.beans.factory.annotation.Autowired private LeaveIntakeAvailability availability;
 public LeaveApplicationController(LeaveApplicationService applications,ApplicationSigningService signing,ApplicationHistoryService history){this.applications=applications;this.signing=signing;this.history=history;}
 @ModelAttribute("administrator") boolean administrator(){return false;}
 @InitBinder("form") void bind(WebDataBinder binder){binder.setAllowedFields("version","leaveTypeId","startDate","endDate","detailKind","location","illness","remarks","commutation","partialDate","partialFraction");}
 @GetMapping public String list(Model m){m.addAttribute("applications",applications.list());m.addAttribute("balances",applications.balances());m.addAttribute("leaveTypes",applications.types());m.addAttribute("canCreate",!applications.availableTypes().isEmpty());return "applications/list";}
 @GetMapping("/new") public String create(Model m){if(applications.availableTypes().isEmpty())return "redirect:/my/leave";m.addAttribute("form",new ApplicationForm());editModel(m,null);return "applications/form";}
 @PostMapping("/new") public String create(@Valid @ModelAttribute("form") ApplicationForm form,BindingResult errors,Model m,jakarta.servlet.http.HttpServletResponse response){
  requireSelection(form);
  if(errors.hasErrors()){response.setStatus(400);editModel(m,null);return "applications/form";}
  return "redirect:/my/leave/"+applications.save(null,form);
 }
 @GetMapping("/{id}/edit") public String edit(@PathVariable UUID id,Model m){
  var a=applications.get(id);LeaveApplicationService.editable(a,a.getVersion(),true);if(applications.availableTypes().isEmpty())return "redirect:/my/leave";m.addAttribute("form",ApplicationForm.from(a));editModel(m,id);return "applications/form";
 }
 @PostMapping("/{id}/edit") public String edit(@PathVariable UUID id,@Valid @ModelAttribute("form") ApplicationForm form,BindingResult errors,Model m,jakarta.servlet.http.HttpServletResponse response){
  applications.get(id);
  requireSelection(form);
  if(errors.hasErrors()){response.setStatus(400);editModel(m,id);return "applications/form";}
  return "redirect:/my/leave/"+applications.save(id,form);
 }
 @GetMapping("/{id}") public String view(@PathVariable UUID id,Model m){review(id,m);return "applications/view";}
 @PostMapping("/{id}/delete") public String delete(@PathVariable UUID id,@RequestParam long version){applications.delete(id,version);return "redirect:/my/leave";}
 @PostMapping("/{id}/sign") public String sign(@PathVariable UUID id,@RequestParam long version,Model m){
  var review=signing.prepareReview(id,version);m.addAttribute("reviewFacts",review.facts());
  m.addAttribute("recordId",id);m.addAttribute("preview",review.preview());m.addAttribute("challenge",review.challenge());return "applications/sign";
 }
 @PostMapping(value="/{id}/submit",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public String submit(@PathVariable UUID id,@RequestParam UUID challenge,@RequestParam String currentPassword,@RequestParam MultipartFile signature)throws java.io.IOException {
  if(signature.getSize()>SignatureImage.LIMIT)throw new gov.lgu.hrmis.leave.FoundationValidationException("Signature exceeds 100 KB.");
  return "redirect:/my/leave/"+signing.submit(id,challenge,currentPassword,signature.getBytes(),signature.getContentType())+"?submitted";
 }
 @GetMapping("/{id}/signature") public ResponseEntity<byte[]> signature(@PathVariable UUID id){
  return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).header("Content-Disposition","inline; filename=applicant-signature.png").body(history.signature(id));
 }
 @GetMapping("/{id}/revisions/{revision}") public String revision(@PathVariable UUID id,@PathVariable int revision,Model m){
  m.addAttribute("leaveApplication",applications.get(id));m.addAttribute("facts",history.revision(id,revision));m.addAttribute("revision",revision);return "applications/revision";
 }
 @GetMapping("/{id}/revisions/{revision}/signature") public ResponseEntity<byte[]> revisionSignature(@PathVariable UUID id,@PathVariable int revision){
  return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(history.signature(id,revision));
 }
 private void requireSelection(ApplicationForm form){availability.requireCreate();if(form.getLeaveTypeId()!=null&&applications.availableTypes().stream().noneMatch(t->t.id().equals(form.getLeaveTypeId())))throw new gov.lgu.hrmis.leave.FoundationValidationException("Choose an offered leave type.");availability.validateDates(form);}
 private void editModel(Model m,UUID id){m.addAttribute("recordId",id);m.addAttribute("types",applications.availableTypes());m.addAttribute("windows",availability.windows());m.addAttribute("requiredDocuments",applications.requiredDocuments());m.addAttribute("employee",applications.employeeFacts());var openings=new HashMap<String,java.time.LocalDate>();for(var balance:applications.balances())if(balance.openingAsOf()!=null)openings.put(balance.leaveCode(),balance.openingAsOf());m.addAttribute("openingDates",openings);}
 private void review(UUID id,Model m){
  var a=applications.get(id);m.addAttribute("leaveApplication",a);m.addAttribute("leaveTypeLabel",!a.isEditable()?a.getLeaveNameSnapshot():applications.types().stream().filter(t->t.id().equals(a.getLeaveTypeId())).map(LeaveApplicationService.LeaveTypeOption::name).findFirst().orElse("Select a leave type"));m.addAttribute("preview",applications.preview(id));
  m.addAttribute("canCreate",!applications.availableTypes().isEmpty());
  if(a.isEditable())m.addAttribute("employee",applications.employeeFacts());
  m.addAttribute("certification",history.certification(id));m.addAttribute("balances",applications.balances());
  m.addAttribute("events",history.events(id));m.addAttribute("routes",history.route(id));m.addAttribute("revisions",history.revisions(id));m.addAttribute("authorityDecision",history.decision(id));
 }
}
