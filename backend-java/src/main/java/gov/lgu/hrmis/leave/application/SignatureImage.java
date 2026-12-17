package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.io.*; import java.security.*; import java.util.HexFormat; import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;
@Component
public class SignatureImage {
 public static final int LIMIT=102400, WIDTH=600, HEIGHT=200;
 public record Validated(byte[] png,String hash) {}
 public Validated validate(byte[] bytes,String contentType) {
  if(bytes==null||bytes.length<50||bytes.length>LIMIT||!"image/png".equals(contentType))
   throw new FoundationValidationException("Draw a fresh signature. Only a PNG signature up to 100 KB is accepted.");
  if(bytes[0]!=(byte)137||bytes[1]!=80||bytes[2]!=78||bytes[3]!=71)
   throw new FoundationValidationException("Invalid signature image.");
  try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
   var readers=ImageIO.getImageReaders(input);
   if(!readers.hasNext()) throw new IOException();
   var reader=readers.next();
   try {
    reader.setInput(input);
    if(!"png".equalsIgnoreCase(reader.getFormatName())||reader.getWidth(0)!=WIDTH||reader.getHeight(0)!=HEIGHT) throw new IOException();
    var image=reader.read(0); int ink=0;
    for(int y=0;y<HEIGHT;y++) for(int x=0;x<WIDTH;x++) {
     int pixel=image.getRGB(x,y);
     if((pixel>>>24)>32 && (((pixel>>16)&255)<220||((pixel>>8)&255)<220||(pixel&255)<220)) ink++;
    }
    if(ink<30||ink>WIDTH*HEIGHT/2) throw new IOException();
    var output=new ByteArrayOutputStream(); ImageIO.write(image,"png",output);var clean=output.toByteArray();
    if(clean.length>LIMIT) throw new IOException();
    return new Validated(clean,hash(clean));
   } finally {reader.dispose();}
  } catch(IOException|RuntimeException e) {throw new FoundationValidationException("Signature must be a nonblank 600 by 200 PNG drawing.");}
 }
 public static String hash(byte[] data) {
  try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
  catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
}
