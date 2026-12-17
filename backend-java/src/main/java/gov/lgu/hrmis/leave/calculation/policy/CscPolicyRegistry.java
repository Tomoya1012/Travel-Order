package gov.lgu.hrmis.leave.calculation.policy;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;
@Component
public class CscPolicyRegistry {
    private final Map<String,CscLeavePolicy> versions;
    public CscPolicyRegistry(List<CscLeavePolicy> policies) {
        var map=new LinkedHashMap<String,CscLeavePolicy>();
        for(var policy:policies) if(map.put(policy.version(),policy)!=null) throw new IllegalStateException("Duplicate policy version");
        versions=Map.copyOf(map);
    }
    public CscLeavePolicy resolve(String version,LocalDate date) {
        var policy=versions.get(version);
        if(policy==null) throw new FoundationValidationException("Unknown CSC policy version.");
        if(date==null||date.isBefore(policy.reference("SECTION_27").effectiveFrom())) throw new FoundationValidationException("Requested date is outside this policy version's supported period.");
        return policy;
    }
}
