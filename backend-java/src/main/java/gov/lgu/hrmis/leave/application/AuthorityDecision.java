package gov.lgu.hrmis.leave.application;
public enum AuthorityDecision {
 APPROVE("Approve", "APPROVING_AUTHORITY_APPROVED"), DISAPPROVE("Disapprove", "APPROVING_AUTHORITY_DISAPPROVED");
 private final String label,event;
 AuthorityDecision(String label,String event){this.label=label;this.event=event;}
 public String getLabel(){return label;} public String event(){return event;}
}
