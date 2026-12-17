package gov.lgu.hrmis.leave.application;
import java.awt.*; import java.awt.image.BufferedImage; import java.io.*; import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test; import org.junit.jupiter.params.ParameterizedTest; import org.junit.jupiter.params.provider.*;
import static org.assertj.core.api.Assertions.*;
class SignatureImageTest {
 SignatureImage validator=new SignatureImage();
 byte[] image(int w,int h,boolean ink)throws Exception{
  var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,w,h);
  if(ink){g.setColor(Color.BLACK);g.drawLine(5,10,w-5,h-10);}g.dispose();var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
 }
 @Test void validDrawingIsNormalizedAndHasIntegrityHash()throws Exception{
  var data=image(600,200,true);var result=validator.validate(data,"image/png");
  assertThat(result.hash()).matches("[a-f0-9]{64}");assertThat(result.hash()).isEqualTo(SignatureImage.hash(result.png()));
  var decoded=ImageIO.read(new ByteArrayInputStream(result.png()));assertThat(decoded.getWidth()).isEqualTo(600);assertThat(decoded.getHeight()).isEqualTo(200);
 }
 @ParameterizedTest @ValueSource(strings={"image/jpeg","image/svg+xml","text/html","application/octet-stream"})
 void arbitraryFormatsAreRejected(String type)throws Exception{var data=image(600,200,true);assertThatThrownBy(()->validator.validate(data,type)).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
 @Test void noSignatureRejected(){assertThatThrownBy(()->validator.validate(null,"image/png")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
 @Test void oversizedRejected(){assertThatThrownBy(()->validator.validate(new byte[102401],"image/png")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
 @Test void forgedPngRejected(){assertThatThrownBy(()->validator.validate("<script>bad</script>".repeat(5).getBytes(),"image/png")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
 @Test void dimensionsCheckedBeforeDecoding()throws Exception{var data=image(601,200,true);assertThatThrownBy(()->validator.validate(data,"image/png")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
 @Test void blankRejected()throws Exception{var data=image(600,200,false);assertThatThrownBy(()->validator.validate(data,"image/png")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
}
