package gov.lgu.hrmis.employee.dto;

import java.util.UUID;

public record AssignmentOption(UUID id, String label, boolean active) { }
