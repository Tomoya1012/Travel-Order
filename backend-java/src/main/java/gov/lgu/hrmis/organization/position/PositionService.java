package gov.lgu.hrmis.organization.position;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.organization.FormValidation;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
@Transactional(readOnly = true)
public class PositionService {

    private final PositionRepository positions;
    private final AuditService audit;

    public PositionService(PositionRepository positions, AuditService audit) {
        this.positions = positions;
        this.audit = audit;
    }

    public List<PositionView> list() {
        return positions.findAllByOrderByTitleAscIdAsc().stream().map(PositionView::from).toList();
    }

    public PositionView get(@NotNull UUID id) {
        return PositionView.from(find(id));
    }

    @Transactional
    public PositionView create(@NotNull @Valid PositionForm form) {
        Position position = new Position(form.getTitle());
        position.revise(form.getTitle(), form.isActive());
        positions.saveAndFlush(position);
        audit.recordCurrentActor("POSITION", position.getId(), "CREATED", null, snapshot(position));
        return PositionView.from(position);
    }

    @Transactional
    @Validated(FormValidation.Update.class)
    public PositionView update(@NotNull UUID id, @NotNull @Valid PositionForm form) {
        Position position = find(id);
        if (form.getVersion() == null || position.getVersion() != form.getVersion()) {
            throw new MasterDataConflictException("This position was changed by another administrator. Reload it before saving.");
        }
        Map<String, Object> before = snapshot(position);
        boolean wasActive = position.isActive();
        position.revise(form.getTitle(), form.isActive());
        positions.saveAndFlush(position);
        String action = wasActive == position.isActive() ? "UPDATED"
                : position.isActive() ? "REACTIVATED" : "DEACTIVATED";
        audit.recordCurrentActor("POSITION", id, action, before, snapshot(position));
        return PositionView.from(position);
    }

    private Position find(UUID id) {
        return positions.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Position not found."));
    }

    private Map<String, Object> snapshot(Position position) {
        return Map.of("title", position.getTitle(), "active", position.isActive(), "version", position.getVersion());
    }
}
