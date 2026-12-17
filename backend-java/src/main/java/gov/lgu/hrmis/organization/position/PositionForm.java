package gov.lgu.hrmis.organization.position;

import gov.lgu.hrmis.organization.FormValidation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public class PositionForm {

    @NotBlank(message = "Enter a position title.")
    @Size(max = 200, message = "Position title must be 200 characters or fewer.")
    private String title;

    private boolean active = true;

    @NotNull(groups = FormValidation.Update.class, message = "Reload this record before saving.")
    @PositiveOrZero(message = "Reload this record before saving.")
    private Long version;

    public static PositionForm from(PositionView position) {
        PositionForm form = new PositionForm();
        form.setTitle(position.title());
        form.setActive(position.active());
        form.setVersion(position.version());
        return form;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title == null ? null : title.strip();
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
