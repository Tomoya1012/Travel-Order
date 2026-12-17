package gov.lgu.hrmis.leave.application;
public enum ApplicationStatus {
 DRAFT("Draft"),
 PENDING_DEPARTMENT_HEAD("Pending Department Head"),
 RETURNED_FOR_CORRECTION("Returned for correction"),
 PENDING_APPROVING_AUTHORITY("Pending Approving Authority"),
 PENDING_HR_CERTIFICATION("Pending HR Certification"),
 DISAPPROVED("Disapproved"),
 FINALIZED("Finalized");
 private final String label;
 ApplicationStatus(String label){this.label=label;} public String getLabel(){return label;}
}
