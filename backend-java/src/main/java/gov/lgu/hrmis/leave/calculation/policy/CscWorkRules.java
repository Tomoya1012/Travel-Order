package gov.lgu.hrmis.leave.calculation.policy;
import java.time.LocalDate;
/** MC14/1999 Table IV and Resolution2600838 amending MC6/2022, V.B.2. */
public final class CscWorkRules {
    public static final int STANDARD_DAY_MINUTES=480;
    public static final int COMPRESSED_DAY_MINUTES=600;
    public static final int COMPRESSED_WEEK_MINUTES=2400;
    public static final LocalDate COMPRESSED_EFFECTIVE_FROM=LocalDate.of(2026,3,6);
    public static final String SOURCE="https://csc.gov.ph/phocadownload/userupload/irmo/policy%20resolutions/2026/CSC%20Resolution%20No.%202600838%20-%20Amendment%20to%20the%20Policies%20on%20Flexible%20Work%20Arrangements%20in%20Governtment%20CSC%20Resolution%20No.%202200209.pdf";
    private CscWorkRules() {}
    public static PolicyReference compressed(String rule) {
        return new PolicyReference("CSC_RES_2600838","CSC_CWW_2026_V1",COMPRESSED_EFFECTIVE_FROM,rule,SOURCE);
    }
}
