package gov.lgu.hrmis.leave.application;
import org.springframework.web.bind.annotation.*; import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.http.HttpStatus; import org.springframework.web.servlet.ModelAndView;
@ControllerAdvice
public class ApplicationUploadAdvice {
 @ExceptionHandler(MaxUploadSizeExceededException.class) ModelAndView tooLarge(){
 var v=new ModelAndView("foundation-error");v.setStatus(HttpStatus.PAYLOAD_TOO_LARGE);v.addObject("message","Upload request is too large. Supporting files are limited to 2 MiB and requests to 3 MiB; signatures remain limited to 100 KB.");return v;
 }
}
