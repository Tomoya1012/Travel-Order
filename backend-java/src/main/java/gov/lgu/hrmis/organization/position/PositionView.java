package gov.lgu.hrmis.organization.position;

import java.util.UUID;

public record PositionView(UUID id, String title, boolean active, long version) {

    static PositionView from(Position position) {
        return new PositionView(position.getId(), position.getTitle(), position.isActive(), position.getVersion());
    }
}
