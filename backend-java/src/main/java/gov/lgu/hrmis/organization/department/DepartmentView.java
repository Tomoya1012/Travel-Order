package gov.lgu.hrmis.organization.department;

import java.util.UUID;

public record DepartmentView(UUID id, String code, String name, boolean active, long version) {

    static DepartmentView from(Department department) {
        return new DepartmentView(department.getId(), department.getCode(), department.getName(),
                department.isActive(), department.getVersion());
    }
}
