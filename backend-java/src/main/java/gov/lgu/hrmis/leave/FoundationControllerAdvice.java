package gov.lgu.hrmis.leave;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
/** Generic errors only; never render SQL or bound password values. */
@ControllerAdvice(basePackages={"gov.lgu.hrmis.leave","gov.lgu.hrmis.identity.authority","gov.lgu.hrmis.work"})
public class FoundationControllerAdvice {
    @ExceptionHandler({FoundationValidationException.class,ConstraintViolationException.class})
    ModelAndView invalid(RuntimeException failure) {
        return error(HttpStatus.BAD_REQUEST,failure instanceof FoundationValidationException ? failure.getMessage()
            : "Invalid input. Check required fields, dates and amounts, then return to the form.");
    }
    @ExceptionHandler({MasterDataConflictException.class,DataIntegrityViolationException.class,ConcurrencyFailureException.class})
    ModelAndView conflict(RuntimeException failure) { return error(HttpStatus.CONFLICT,"The change conflicts with an existing record or concurrent update. Reload and check dates, references and duplicate records."); }
    private ModelAndView error(HttpStatus status,String message) {
        var view=new ModelAndView("foundation-error");view.setStatus(status);view.addObject("message",message);return view;
    }
}
