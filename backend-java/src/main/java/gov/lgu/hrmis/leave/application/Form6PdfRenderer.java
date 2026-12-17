package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.JsonNode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.io.*;
import java.time.Instant;
import java.util.*;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Component;

/** Fixed Form 6 structure with a paginated evidence appendix; no network or filesystem input. */
@Component
public class Form6PdfRenderer {
    public static final String VERSION="CSC6-2020-layout-2-data-3";
    private static final float WIDTH=612,HEIGHT=936;
    public byte[] render(JsonNode evidence,Map<String,Object> signatures,Instant generatedAt) {
        try(var doc=new PDDocument();var output=new ByteArrayOutputStream()) {
            var info=doc.getDocumentInformation();info.setTitle("CSC Form No. 6 - Finalized application");info.setCreator(VERSION);
            var date=GregorianCalendar.from(generatedAt.atZone(java.time.ZoneOffset.UTC));info.setCreationDate(date);info.setModificationDate(date);
            // PDFBox otherwise creates a variable file identifier even for identical inputs.
            var ids=new COSArray();var identifier=new COSString(SignatureImage.hash((evidence.toString()+generatedAt+VERSION).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            ids.add(identifier);ids.add(identifier);doc.getDocument().getTrailer().setItem(COSName.ID,ids);
            try(var fontStream=PDDocument.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
                var font=PDType0Font.load(doc,Objects.requireNonNull(fontStream));
                var s=evidence.path("submission");var hr=evidence.path("hr");var head=evidence.path("head");var authority=evidence.path("authority");
                try(var page=new Page(doc,font)) {
                    page.text(30,28,9,"Civil Service Form No. 6");page.text(30,40,9,"Revised 2020");page.text(531,28,9,"ANNEX A");
                    page.text(229,53,11,"Republic of the Philippines");
                    var agency=evidence.path("prospective").path("HR_CERTIFICATION").path("agency");
                    page.value(70,70,472,agency.isObject()?value(agency,"agency_name"):"Agency name / address: not recorded in historical evidence");
                    page.box(470,83,112,35);page.text(479,96,7,"Stamp of Date of Receipt");
                    page.text(219,111,15,"APPLICATION FOR LEAVE");
                    page.box(30,130,552,89);page.line(30,173,582,173);
                    page.text(36,144,9,"1. OFFICE/DEPARTMENT");page.value(36,160,185,value(s,"department_snapshot"));
                    page.text(230,144,9,"2. NAME: (Last)                 (First)                (Middle)");
                    page.value(230,160,345,value(s,"last_name_snapshot")+", "+value(s,"first_name_snapshot")+" "+optional(s,"middle_name_snapshot")+" "+optional(s,"suffix_snapshot"));
                    page.text(36,188,9,"3. DATE OF FILING");page.value(36,204,134,value(s,"filing_date"));
                    page.text(182,188,9,"4. POSITION");page.value(182,204,240,value(s,"position_snapshot"));
                    page.text(440,188,9,"5. SALARY");page.value(440,204,133,value(s,"salary_snapshot"));
                    page.band(219,"6. DETAILS OF APPLICATION");page.box(30,239,552,269);page.line(306,239,306,508);
                    page.text(36,254,9,"6.A TYPE OF LEAVE TO BE AVAILED OF");
                    String[] types={"Vacation Leave","Mandatory/Forced Leave","Sick Leave","Maternity Leave","Paternity Leave","Special Privilege Leave","Solo Parent Leave","Study Leave","10-Day VAWC Leave","Rehabilitation Privilege","Special Leave Benefits for Women","Special Emergency (Calamity) Leave","Adoption Leave","Others"};
                    for(int i=0;i<types.length;i++)page.check(39,270+i*16,types[i],(i==0&&value(s,"leave_code_snapshot").equals("VL"))||(i==2&&value(s,"leave_code_snapshot").equals("SL")));
                    page.text(313,254,9,"6.B DETAILS OF LEAVE");page.text(313,272,8,"In case of Vacation/Special Privilege Leave:");
                    page.check(316,288,"Within the Philippines",value(s,"detail_kind").equals("WITHIN_PHILIPPINES"));
                    page.check(316,307,"Abroad (Specify)",value(s,"detail_kind").equals("ABROAD"));
                    page.value(327,323,247,optional(s,"location"));
                    page.text(313,342,8,"In case of Sick Leave:");
                    page.check(316,358,"In Hospital (Specify Illness)",value(s,"detail_kind").equals("IN_HOSPITAL"));
                    page.check(316,377,"Out Patient (Specify Illness)",value(s,"detail_kind").equals("OUT_PATIENT"));
                    page.value(327,393,247,optional(s,"illness"));
                    page.text(313,411,8,"In case of Special Leave Benefits for Women:");page.text(313,425,8,"(Specify Illness) __________________________");
                    page.text(313,441,8,"In case of Study Leave:");page.check(316,456,"Completion of Master's Degree",false);page.check(316,472,"BAR/Board Examination Review",false);
                    page.text(313,488,8,"Other purpose:");page.check(390,488,"Monetization of Leave Credits",false);page.check(316,502,"Terminal Leave",false);
                    page.box(30,508,552,101);page.line(306,508,306,609);
                    page.text(36,524,9,"6.C NUMBER OF WORKING DAYS APPLIED FOR");page.value(36,542,263,value(s,"working_days"));
                    page.text(36,560,9,"INCLUSIVE DATES");page.value(36,578,263,value(s,"start_date")+" to "+value(s,"end_date"));
                    page.text(313,524,9,"6.D COMMUTATION");page.check(316,541,"Not Requested",value(s,"commutation").equals("NOT_REQUESTED"));page.check(450,541,"Requested",value(s,"commutation").equals("REQUESTED"));
                    page.signature(doc,evidence,signatures,"applicant",373,552,126,42);page.text(376,604,8,"(Signature of Applicant)");
                    page.band(609,"7. DETAILS OF ACTION ON APPLICATION");page.box(30,629,552,186);page.line(306,629,306,815);
                    page.text(36,645,9,"7.A CERTIFICATION OF LEAVE CREDITS");page.text(36,661,9,"As of "+value(hr,"effective_date"));
                    page.text(156,680,8,"Vacation Leave");page.text(231,680,8,"Sick Leave");
                    String[] balances={"balance_before","certified_charge","balance_after"};String[] labels={"Total Earned","Less this application","Balance"};
                    for(int i=0;i<3;i++) {
                        float y=699+i*20;page.text(36,y,8,labels[i]);
                        page.text(164,y,8,balance(evidence,"VL",i,balances[i]));
                        page.text(235,y,8,balance(evidence,"SL",i,balances[i]));
                    }
                    page.signature(doc,evidence,signatures,"hr",97,750,126,42);page.value(36,799,263,printed(evidence,"HR_CERTIFICATION","printed_name"));page.value(36,811,263,printed(evidence,"HR_CERTIFICATION","printed_title"));
                    page.text(313,645,9,"7.B RECOMMENDATION");page.check(316,666,"For approval",value(head,"action").equals("FOR_APPROVAL"));
                    page.check(316,685,"For disapproval due to",value(head,"action").equals("FOR_DISAPPROVAL"));
                    page.value(327,704,246,optional(head,"remarks"));
                    if(head.isNull() && s.hasNonNull("direct_head_assignment_id")) {
                        page.value(313,799,263,"Not applicable: applicant is Department Head");
                    } else {
                        page.signature(doc,evidence,signatures,"head",377,750,126,42);page.value(313,799,263,printed(evidence,"DEPARTMENT_HEAD","printed_name"));page.value(313,811,263,printed(evidence,"DEPARTMENT_HEAD","printed_title"));
                    }
                    page.box(30,815,552,93);page.text(36,830,9,"7.C APPROVED FOR:");page.text(313,830,9,"7.D DISAPPROVED DUE TO:");
                    var allocation=hr.hasNonNull("days_with_pay")?hr:authority;
                    page.text(36,845,9,value(allocation,"days_with_pay")+" days with pay");page.text(36,859,9,value(allocation,"days_without_pay")+" days without pay");
                    page.value(36,873,227,optional(authority,"other_particulars")+"  others (Specify)");page.text(313,845,8,"Not applicable - approved");
                    page.signature(doc,evidence,signatures,"authority",378,848,105,35);page.value(282,893,291,printed(evidence,"APPROVING_AUTHORITY","printed_name"));page.value(282,904,291,printed(evidence,"APPROVING_AUTHORITY","printed_title"));
                    page.text(30,924,7,"Finalized historical copy - see evidence appendix for full values, provenance and unrecorded fields.");
                }
                try(var appendix=new Appendix(doc,font)) {
                    appendix.add("FORM 6 - FINALIZED EVIDENCE APPENDIX");
                    appendix.add("Document layout: "+VERSION+"; generated: "+generatedAt);
                    appendix.add("Application: "+value(s,"reference")+"; revision: "+value(hr,"revision"));
                    appendix.add("HR certification: "+value(hr,"id")+"; ledger transaction: "+value(hr,"transaction_id"));
                    appendix.add("Final certified credit charge: "+value(hr,"certified_charge")+"; submitted working days: "+value(s,"working_days"));
                    appendix.add(hr.hasNonNull("days_with_pay")?"Section 7.C uses HR-certified chargeable units: all paid if sufficient balance, otherwise all unpaid with no deduction.":"Legacy approved days with pay and certified credit charge were recorded separately.");
                    appendix.add("Unrecorded agency identity, authority printed names/titles or account balances are explicitly marked, never inferred. Address/logo and receipt stamp are not recorded. Account labels identify routing evidence, not verified printed names.");
                    appendix.add("Prospective signing/certification snapshots: "+evidence.path("prospective"));
                    appendix.add("Supporting evidence manifest: "+evidence.path("supporting"));
                    appendix.add("Supporting review evidence: "+evidence.path("supportingReviews"));
                    appendix.add("7.A Total Earned represents the HR-certified available balance before this deduction, including the verified opening and ledger credits/adjustments; it is not a reconstructed accrual total.");
                    appendix.add("Electronic signature images are reproduced from the signed revision. This PDF is not a PKI-signed document. Unselected leave options do not establish eligibility or policy.");
                    appendix.add("Layout source: CSC Form No. 6, Revised 2020, Annex A to CSC MC No. 05, s. 2021. Official instructions remain available from the CSC; this appendix does not replace those instructions.");
                    for(String field:List.of("employee_no_snapshot","department_snapshot","last_name_snapshot","first_name_snapshot","middle_name_snapshot","suffix_snapshot","position_snapshot","salary_snapshot","filing_date","leave_code_snapshot","leave_name_snapshot","detail_kind","location","illness","remarks","start_date","end_date","working_days","partial_date","partial_fraction","commutation"))
                        appendix.add(field+": "+value(s,field));
                    for(String stage:List.of("applicant","head","authority","hr")) {
                        var f=evidence.path(stage);appendix.add(stage+" evidence: "+value(f,"id")+"; signed: "+value(f,"signed_at")+"; signature SHA-256: "+value(f,"sha256"));
                        if(stage.equals("head")||stage.equals("authority"))appendix.add(stage+" action: "+value(f,"action")+"; remarks: "+value(f,"remarks"));
                    }
                    appendix.add("HR balance before: "+value(hr,"balance_before")+"; after: "+value(hr,"balance_after")+"; effective date: "+value(hr,"effective_date"));
                    for(var r:evidence.path("routes"))appendix.add("Routing: "+value(r,"stage")+" / "+value(r,"authority_type")+"; stored account: "+value(r,"approver_name")+"; assignment: "+value(r,"authority_assignment_id")+"; version: "+value(r,"authority_version"));
                }
                doc.save(output);return output.toByteArray();
            }
        } catch(IOException|IllegalArgumentException ex) {
            throw new FoundationValidationException("Form 6 could not represent the stored text or signature. Contact HR; no document was saved.");
        }
    }
    private static String value(JsonNode n,String key){return n.path(key).isMissingNode()||n.path(key).isNull()?"Not recorded":n.path(key).asText();}
    private static String balance(JsonNode e,String code,int row,String legacyKey){
        var b=e.path("prospective").path("HR_CERTIFICATION").path("balances").path(code);
        if(b.isObject())return value(b,List.of("before","charge","after").get(row));
        return value(e.path("submission"),"leave_code_snapshot").equals(code)?value(e.path("hr"),legacyKey):"Not recorded";
    }
    private static String printed(JsonNode e,String stage,String field){
        var a=e.path("prospective").path(stage).path("authority");
        return a.isObject()?value(a,field):field.equals("printed_name")?"Account: "+route(e,stage):"Verified title: Not recorded";
    }
    private static String optional(JsonNode n,String key){return n.path(key).isMissingNode()||n.path(key).isNull()?"":n.path(key).asText();}
    private static String route(JsonNode n,String stage){for(var r:n.path("routes"))if(value(r,"stage").equals(stage))return value(r,"approver_name");return "Not recorded";}
    private static String clean(String s){return s.replaceAll("[\\p{Cc}\\p{Cf}]"," ");}
    private static class Page implements AutoCloseable {
        final PDPageContentStream stream;final PDType0Font font;
        Page(PDDocument doc,PDType0Font font)throws IOException{this.font=font;var p=new PDPage(new PDRectangle(WIDTH,HEIGHT));doc.addPage(p);stream=new PDPageContentStream(doc,p);stream.setLineWidth(.5f);}
        void text(float x,float y,float size,String s)throws IOException{stream.beginText();stream.setFont(font,size);stream.newLineAtOffset(x,HEIGHT-y);stream.showText(clean(s));stream.endText();}
        void value(float x,float y,float width,String s)throws IOException{String t=clean(s);float size=9;while(size>7&&font.getStringWidth(t)/1000*size>width)size-=.25f;if(font.getStringWidth(t)/1000*size>width)t="See evidence appendix";text(x,y,size,t);}
        void line(float x,float y,float endX,float endY)throws IOException{stream.moveTo(x,HEIGHT-y);stream.lineTo(endX,HEIGHT-endY);stream.stroke();}
        void box(float x,float y,float width,float height)throws IOException{stream.addRect(x,HEIGHT-y-height,width,height);stream.stroke();}
        void band(float y,String label)throws IOException{box(30,y,552,20);text(187,y+14,10,label);}
        void check(float x,float y,String label,boolean checked)throws IOException{box(x,y-8,7,7);if(checked){line(x,y-8,x+7,y-1);line(x,y-1,x+7,y-8);}text(x+12,y,8,label);}
        void signature(PDDocument doc,JsonNode evidence,Map<String,Object> signatures,String stage,float x,float y,float w,float h)throws IOException {
            byte[] bytes=(byte[])signatures.get(stage);
            if(bytes==null||!SignatureImage.hash(bytes).equals(Form6PdfRenderer.value(evidence.path(stage),"sha256")))throw new IOException("Signature evidence mismatch");
            var image=PDImageXObject.createFromByteArray(doc,bytes,stage);
            if(image.getWidth()!=600||image.getHeight()!=200)throw new IOException("Signature dimensions mismatch");
            stream.drawImage(image,x,HEIGHT-y-h,w,h);
        }
        public void close()throws IOException{stream.close();}
    }
    private static class Appendix implements AutoCloseable {
        final PDDocument doc;final PDType0Font font;Page page;float y=40;
        Appendix(PDDocument doc,PDType0Font font)throws IOException{this.doc=doc;this.font=font;page=new Page(doc,font);}
        void add(String text)throws IOException{
            String remaining=clean(text);while(!remaining.isEmpty()){
                int end=0;float width=0;while(end<remaining.length()) {int next=end+Character.charCount(remaining.codePointAt(end));float nextWidth=font.getStringWidth(remaining.substring(end,next))/1000*9;if(width+nextWidth>548)break;width+=nextWidth;end=next;}
                if(end==0)throw new IOException("Unrepresentable text");
                if(end<remaining.length()){int space=remaining.lastIndexOf(' ',end);if(space>0)end=space;}
                if(y>890){page.close();page=new Page(doc,font);y=40;}
                page.text(30,y,9,remaining.substring(0,end));y+=13;remaining=remaining.substring(end).stripLeading();
            }y+=6;
        }
        public void close()throws IOException{page.close();}
    }
}
