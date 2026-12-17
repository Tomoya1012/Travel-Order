package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.leave.FoundationValidationException;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;

/** Private bounded intake; validation is not a malware scan. Original bytes are retained. */
final class SupportingFile {
    static final int LIMIT=2*1024*1024;
    record Validated(byte[] bytes,String filename,String mime,String hash) {}
    static Validated validate(byte[] bytes,String filename,String mime) {
        if(bytes==null||bytes.length==0||bytes.length>LIMIT)throw invalid();
        String detected;
        try {
            if(bytes.length>=5&&new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) {
                detected="application/pdf";
                if(!new String(bytes,Math.max(0,bytes.length-1024),Math.min(bytes.length,1024),java.nio.charset.StandardCharsets.ISO_8859_1).contains("%%EOF"))throw invalid();
                try(var pdf=Loader.loadPDF(bytes)) {
                    if(pdf.isEncrypted()||pdf.getNumberOfPages()<1||pdf.getNumberOfPages()>20)throw invalid();
                    // Reject active/embedded content anywhere in the object graph.
                    var seen=Collections.newSetFromMap(new IdentityHashMap<org.apache.pdfbox.cos.COSBase,Boolean>());
                    var pending=new ArrayDeque<org.apache.pdfbox.cos.COSBase>();pending.add(pdf.getDocumentCatalog().getCOSObject());
                    while(!pending.isEmpty()) {
                        var v=pending.removeFirst();if(!seen.add(v))continue;
                        if(seen.size()>100000)throw invalid();
                        if(v instanceof org.apache.pdfbox.cos.COSObject o){if(o.getObject()!=null)pending.add(o.getObject());}
                        else if(v instanceof org.apache.pdfbox.cos.COSDictionary d)for(var k:d.keySet()) {
                            if(Set.of("JS","JavaScript","OpenAction","AA","EmbeddedFiles","EF","Launch","RichMedia","XFA","AcroForm","URI").contains(k.getName()))throw invalid();
                            var item=d.getItem(k);if(item!=null)pending.add(item);
                        } else if(v instanceof org.apache.pdfbox.cos.COSArray a)for(var item:a)if(item!=null)pending.add(item);
                    }
                }
            } else {
                boolean png=bytes.length>=8&&Arrays.equals(Arrays.copyOf(bytes,8),new byte[]{(byte)137,80,78,71,13,10,26,10});
                boolean jpeg=bytes.length>=4&&bytes[0]==(byte)255&&bytes[1]==(byte)216&&bytes[bytes.length-2]==(byte)255&&bytes[bytes.length-1]==(byte)217;
                if(!png&&!jpeg)throw invalid();detected=png?"image/png":"image/jpeg";
                if(png)validatePng(bytes);
                try(var in=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                    var readers=ImageIO.getImageReaders(in);if(!readers.hasNext())throw invalid();var reader=readers.next();
                    try{reader.setInput(in);int w=reader.getWidth(0),h=reader.getHeight(0);if(w<1||h<1||(long)w*h>12000000)throw invalid();if(reader.read(0)==null)throw invalid();}finally{reader.dispose();}
                }
            }
        } catch(IOException|RuntimeException ex){throw invalid();}
        if(!detected.equals(mime))throw invalid();
        String safe=filename==null?"document":filename.replace('\\','/');safe=safe.substring(safe.lastIndexOf('/')+1).replaceAll("[^A-Za-z0-9._ -]","_");
        safe=safe.replaceAll("^\\.+","").strip();if(safe.isBlank())safe="document";if(safe.length()>100)safe=safe.substring(0,100);
        return new Validated(bytes.clone(),safe,detected,SignatureImage.hash(bytes));
    }
    private static void validatePng(byte[] bytes){
        var b=java.nio.ByteBuffer.wrap(bytes);b.position(8);boolean end=false;
        while(b.remaining()>=12){int length=b.getInt();if(length<0||length>b.remaining()-8)throw invalid();int start=b.position();int type=b.getInt();b.position(b.position()+length);long expected=Integer.toUnsignedLong(b.getInt());var crc=new java.util.zip.CRC32();crc.update(bytes,start,length+4);if(crc.getValue()!=expected)throw invalid();if(type==0x49454e44){if(length!=0||b.hasRemaining())throw invalid();end=true;break;}}
        if(!end)throw invalid();
    }
    private static FoundationValidationException invalid(){return new FoundationValidationException("Upload a valid, non-empty PDF, JPEG or PNG of at most 2 MiB. PDFs must have 1–20 pages and no encryption, forms or active/embedded content; images may have at most 12 million pixels.");}
}
