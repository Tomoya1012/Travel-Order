package gov.lgu.hrmis.leave.type;
import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.account.LeaveAccountRepository;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.security.FoundationActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
@Service @Validated @Transactional(readOnly=true) @PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class LeaveTypeService {
    private final LeaveTypeRepository types;
    private final LeaveAccountRepository accounts;
    private final AuditService audit;
    private final FoundationActor actor;
    public LeaveTypeService(LeaveTypeRepository types,LeaveAccountRepository accounts,AuditService audit,FoundationActor actor) {
        this.types=types; this.accounts=accounts; this.audit=audit; this.actor=actor;
    }
    public List<LeaveTypeView> list() { return types.findAllByOrderByCodeAsc().stream().map(LeaveTypeView::from).toList(); }
    public LeaveTypeView get(@NotNull UUID id) { return LeaveTypeView.from(types.findById(id).orElseThrow(()->new MasterDataNotFoundException("Leave type not found."))); }
    @Transactional
    public UUID save(UUID id,@NotNull @Valid LeaveTypeForm form) {
        UUID actorId=actor.require(RoleCode.SYSTEM_ADMIN);
        LeaveType value=id==null?new LeaveType(form):types.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Leave type not found."));
        Map<String,Object> before=id==null?null:snapshot(value);
        if (id!=null) {
            if (form.getVersion()==null || form.getVersion()!=value.getVersion()) throw new MasterDataConflictException("Leave type changed. Reload before saving.");
            if (accounts.existsByLeaveTypeId(id) && (!value.getCode().equals(form.getCode()) || value.isCreditBased()!=form.isCreditBased())) {
                throw new FoundationValidationException("A leave type with verified accounts must retain its code and credit basis.");
            }
            value.revise(form);
        }
        types.findByCode(form.getCode()).filter(t->!t.getId().equals(value.getId())).ifPresent(t->{throw new MasterDataConflictException("Leave code already exists.");});
        types.saveAndFlush(value);
        audit.record(actorId,"LEAVE_TYPE",value.getId(),id==null?"CREATED":"UPDATED",before,snapshot(value));
        return value.getId();
    }
    private Map<String,Object> snapshot(LeaveType t) {
        var map=new LinkedHashMap<String,Object>();
        map.put("code",t.getCode());map.put("name",t.getName());map.put("description",t.getDescription());
        map.put("active",t.isActive());map.put("creditBased",t.isCreditBased());map.put("version",t.getVersion());return map;
    }
}
