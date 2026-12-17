package gov.lgu.hrmis.identity.authority;
import gov.lgu.hrmis.identity.entity.*;
import java.time.LocalDate;
import java.util.UUID;
public record AuthorityView(UUID id, AuthorityType authorityType, UUID userId, String username, UUID departmentId,
        String departmentName, LocalDate effectiveFrom, LocalDate effectiveTo, boolean active, long version) {
    public static AuthorityView from(SigningAuthority a) {
        return new AuthorityView(a.getId(),a.getAuthorityType(),a.getUser().getId(),a.getUser().getUsername(),
            a.getDepartment()==null?null:a.getDepartment().getId(),a.getDepartment()==null?"LGU-wide":a.getDepartment().getName(),
            a.getEffectiveFrom(),a.getEffectiveTo(),a.isActive(),a.getVersion());
    }
}
