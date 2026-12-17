package gov.lgu.hrmis.organization.department;

import gov.lgu.hrmis.organization.FormValidation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public class DepartmentForm {

    @NotBlank(message = "Enter a department code.")
    @Size(max = 50, message = "Department code must be 50 characters or fewer.")
    private String code;

    @NotBlank(message = "Enter a department name.")
    @Size(max = 200, message = "Department name must be 200 characters or fewer.")
    private String name;

    private boolean active = true;

    @NotNull(groups = FormValidation.Update.class, message = "Reload this record before saving.")
    @PositiveOrZero(message = "Reload this record before saving.")
    private Long version;

    public static DepartmentForm from(DepartmentView department) {
        DepartmentForm form = new DepartmentForm();
        form.setCode(department.code());
        form.setName(department.name());
        form.setActive(department.active());
        form.setVersion(department.version());
        return form;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code == null ? null : code.strip();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? null : name.strip();
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
