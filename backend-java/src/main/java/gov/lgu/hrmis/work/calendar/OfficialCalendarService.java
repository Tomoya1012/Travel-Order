package gov.lgu.hrmis.work.calendar;
import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.security.FoundationActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
@Service @Validated @Transactional(readOnly=true) @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class OfficialCalendarService {
    private final OfficialCalendarRepository calendar;
    private final FoundationActor actor;
    private final AuditService audit;
    public OfficialCalendarService(OfficialCalendarRepository calendar,FoundationActor actor,AuditService audit) { this.calendar=calendar;this.actor=actor;this.audit=audit; }
    public List<CalendarDayView> list() { return calendar.findAllByOrderByDateDescScopeAsc().stream().map(CalendarDayView::from).toList(); }
    public CalendarDayView get(@NotNull UUID id) { return CalendarDayView.from(calendar.findById(id).orElseThrow(()->new MasterDataNotFoundException("Calendar record not found."))); }
    public List<CalendarDayView> between(@NotNull LocalDate from,@NotNull LocalDate through) {
        return calendar.findAllByActiveTrueAndDateBetweenOrderByDateAscScopeAsc(from,through).stream().map(CalendarDayView::from).toList();
    }
    @Transactional
    public UUID save(UUID id,@NotNull @Valid CalendarDayForm form) {
        UUID creator=actor.requireAny(RoleCode.SYSTEM_ADMIN,RoleCode.HR);
        var value=id==null?new OfficialCalendarDay(form,creator):calendar.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Calendar record not found."));
        var before=id==null?null:snapshot(value);
        if(id!=null && (form.getVersion()==null||form.getVersion()!=value.getVersion())) throw new MasterDataConflictException("Calendar record changed. Reload before saving.");
        value.revise(form);calendar.saveAndFlush(value);
        audit.record(creator,"OFFICIAL_CALENDAR",value.getId(),id==null?"CREATED":"UPDATED",before,snapshot(value));return value.getId();
    }
    private Map<String,Object> snapshot(OfficialCalendarDay d) {
        var m=new LinkedHashMap<String,Object>();m.put("date",d.getDate().toString());m.put("name",d.getName());m.put("type",d.getType().name());m.put("scope",d.getScope().name());
        m.put("active",d.isActive());m.put("announcedOn",Objects.toString(d.getAnnouncedOn(),null));m.put("sourceReference",d.getSourceReference());m.put("remarks",d.getRemarks());m.put("version",d.getVersion());return m;
    }
}
