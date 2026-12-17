package gov.lgu.hrmis.api;

import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import jakarta.validation.ConstraintViolationException;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages="gov.lgu.hrmis.api")
public class ApiExceptionHandler {
    @ExceptionHandler({FoundationValidationException.class,ConstraintViolationException.class,MethodArgumentNotValidException.class})
    public ResponseEntity<Map<String,String>> invalid(Exception failure) {
        String detail=failure instanceof FoundationValidationException?failure.getMessage():"Invalid input. Check the submitted fields and values.";
        return ResponseEntity.unprocessableEntity().body(Map.of("detail",detail));
    }
    @ExceptionHandler({MasterDataConflictException.class,DataIntegrityViolationException.class,ConcurrencyFailureException.class})
    public ResponseEntity<Map<String,String>> conflict(Exception failure) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("detail","The change conflicts with an existing record or concurrent update."));
    }
}
