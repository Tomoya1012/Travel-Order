package gov.lgu.hrmis.leave.application;

import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class SupportingFileTest {
    byte[] image(String format)throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(20,20,BufferedImage.TYPE_INT_RGB),format,out);return out.toByteArray();}
    @ParameterizedTest @ValueSource(strings={"png","jpeg"}) void validatesImageContent(String format)throws Exception{var bytes=image(format);var f=SupportingFile.validate(bytes,"fictional."+format,"image/"+format);assertThat(f.bytes()).isEqualTo(bytes);assertThat(f.hash()).isEqualTo(SignatureImage.hash(bytes));}
    @Test void validatesSimplePdf()throws Exception{try(var pdf=new PDDocument();var out=new ByteArrayOutputStream()){pdf.addPage(new PDPage());pdf.save(out);assertThat(SupportingFile.validate(out.toByteArray(),"fictional.pdf","application/pdf").mime()).isEqualTo("application/pdf");}}
    @ParameterizedTest @ValueSource(strings={"empty","oversize","garbage","truncated-pdf","truncated-png","mismatch"}) void rejectsInvalidContent(String kind)throws Exception{
        byte[] bytes=switch(kind){case "empty"->new byte[0];case "oversize"->new byte[SupportingFile.LIMIT+1];case "garbage"->new byte[]{1,2,3};case "truncated-pdf"->"%PDF-1.7\ninvalid".getBytes();case "truncated-png"->new byte[]{(byte)137,80,78,71,13,10,26,10};default->image("png");};
        assertThatThrownBy(()->SupportingFile.validate(bytes,"fake.pdf","application/pdf")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);
    }
    @ParameterizedTest @ValueSource(strings={"../../private.png","C:\\secret\\fictional.png","evil\r\nHeader.png","..."}) void sanitizesDisplayFilename(String name)throws Exception{var f=SupportingFile.validate(image("png"),name,"image/png");assertThat(f.filename()).doesNotContain("/","\\","\r","\n").isNotBlank();}
    @Test void rejectsPdfActiveContent()throws Exception{try(var pdf=new PDDocument();var out=new ByteArrayOutputStream()){pdf.addPage(new PDPage());pdf.getDocumentCatalog().getCOSObject().setString("JS","fictional script");pdf.save(out);assertThatThrownBy(()->SupportingFile.validate(out.toByteArray(),"fictional.pdf","application/pdf")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}}
    @Test void rejectsExcessiveImageDimensions()throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(4000,3001,BufferedImage.TYPE_BYTE_GRAY),"png",out);assertThatThrownBy(()->SupportingFile.validate(out.toByteArray(),"fictional.png","image/png")).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);}
}
