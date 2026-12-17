package gov.lgu.hrmis.leave.application;
public enum Commutation {
 NOT_REQUESTED("Not requested"),
 REQUESTED("Requested");
 private final String label;
 Commutation(String label){this.label=label;} public String getLabel(){return label;}
}
