package gov.lgu.hrmis.organization.position;

import gov.lgu.hrmis.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.Objects;

@Entity
@Table(name = "positions")
public class Position extends AuditedEntity {

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false)
    private boolean active = true;

    @Version
    @Column(nullable = false)
    private long version;

    protected Position() {
    }

    public Position(String title) {
        this.title = Objects.requireNonNull(title, "title");
    }

    public String getTitle() {
        return title;
    }

    public boolean isActive() {
        return active;
    }

    public long getVersion() {
        return version;
    }

    public void revise(String title, boolean active) {
        this.title = Objects.requireNonNull(title, "title");
        this.active = active;
    }
}
