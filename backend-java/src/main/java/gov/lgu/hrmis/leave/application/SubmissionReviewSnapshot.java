package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import gov.lgu.hrmis.employee.entity.Employee;
import java.time.LocalDate;
import java.util.TreeMap;

/** Canonical signed facts, excluding generated timestamps and other volatile metadata. */
final class SubmissionReviewSnapshot {
    private SubmissionReviewSnapshot() {}
    static JsonNode create(ObjectMapper json,LeaveApplication a,Employee e,
            LeaveApplicationService.LeaveTypeOption type,ApplicationPreview preview,LocalDate date){
        var facts=new TreeMap<String,Object>();
        facts.put("snapshotVersion",1);facts.put("applicationId",a.getId());facts.put("applicationVersion",a.version);
        facts.put("revision",a.status==ApplicationStatus.RETURNED_FOR_CORRECTION?a.revision+1:a.revision);
        facts.put("reference",a.reference);facts.put("employeeId",e.getId());facts.put("employeeVersion",e.getVersion());
        facts.put("employeeNo",e.getEmployeeNo());facts.put("firstName",e.getFirstName());facts.put("lastName",e.getLastName());
        facts.put("middleName",e.getMiddleName());facts.put("suffix",e.getSuffix());facts.put("salary",e.getSalary());
        facts.put("departmentId",e.getDepartment().getId());facts.put("department",e.getDepartment().getName());
        facts.put("positionId",e.getPosition().getId());facts.put("position",e.getPosition().getTitle());
        facts.put("leaveTypeId",type.id());facts.put("leaveCode",type.code());facts.put("leaveName",type.name());
        facts.put("startDate",a.startDate);facts.put("endDate",a.endDate);facts.put("partialDate",a.partialDate);
        facts.put("partialFraction",a.partialFraction);facts.put("detailKind",a.detailKind);facts.put("location",a.location);
        facts.put("illness",a.illness);facts.put("remarks",a.remarks);facts.put("commutation",a.commutation);
        facts.put("filingDate",date);facts.put("preview",preview);
        return canonical(json.valueToTree(facts));
    }
    static JsonNode canonical(JsonNode node){
        if(node.isObject()){
            var sorted=new TreeMap<String,JsonNode>();node.fields().forEachRemaining(e->sorted.put(e.getKey(),canonical(e.getValue())));
            var result=JsonNodeFactory.instance.objectNode();sorted.forEach(result::set);return result;
        }
        if(node.isArray()){
            var result=JsonNodeFactory.instance.arrayNode();node.forEach(value->result.add(canonical(value)));return result;
        }
        if(node.isNumber())return DecimalNode.valueOf(node.decimalValue().stripTrailingZeros());
        return node;
    }
    static String digest(JsonNode facts){return SignatureImage.hash(canonical(facts).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
}
