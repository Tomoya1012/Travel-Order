package gov.lgu.hrmis.leave.application;

/** CSC Form 6 section 7.B recommendations; return is an internal correction action. */
public enum HeadDecision {
    FOR_APPROVAL("For approval", "DEPARTMENT_HEAD_RECOMMENDED"),
    FOR_DISAPPROVAL("For disapproval", "DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL"),
    RETURN_FOR_CORRECTION("Return for correction", "DEPARTMENT_HEAD_RETURNED");

    private final String label;
    private final String event;
    HeadDecision(String label, String event) { this.label=label; this.event=event; }
    public String getLabel() { return label; }
    public String event() { return event; }
}
