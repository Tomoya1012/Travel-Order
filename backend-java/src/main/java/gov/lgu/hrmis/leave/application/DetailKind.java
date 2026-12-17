package gov.lgu.hrmis.leave.application;
public enum DetailKind {
 WITHIN_PHILIPPINES("Within the Philippines"),
 ABROAD("Abroad"),
 IN_HOSPITAL("In hospital"),
 OUT_PATIENT("Out patient");
 private final String label;
 DetailKind(String label){this.label=label;} public String getLabel(){return label;}
}
