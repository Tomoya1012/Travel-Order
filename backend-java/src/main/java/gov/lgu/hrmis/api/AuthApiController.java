package gov.lgu.hrmis.api;

import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import gov.lgu.hrmis.security.AccountPrincipal;
import gov.lgu.hrmis.security.LoginAttemptThrottle;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthApiController {
    private final AuthenticationManager authenticationManager;
    private final UserAccountRepository accounts;
    private final UserRoleRepository roles;
    private final LoginAttemptThrottle throttle;

    public AuthApiController(AuthenticationManager authenticationManager, UserAccountRepository accounts,
            UserRoleRepository roles, LoginAttemptThrottle throttle) {
        this.authenticationManager = authenticationManager;
        this.accounts = accounts;
        this.roles = roles;
        this.throttle = throttle;
    }

    @GetMapping("/csrf")
    public CsrfView csrf(CsrfToken token) { return new CsrfView(token.getToken()); }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginBody body, HttpServletRequest request,
            HttpServletResponse response) {
        try {
            if (body == null || body.username() == null || body.username().isBlank() || body.password() == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorBody("Invalid username or password."));
            }
            String login = body.username();
            if (login != null && login.contains("@")) {
                login = accounts.findByEmail(login).map(account -> account.getUsername()).orElse(login);
            }
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(login, body.password()));
            throttle.succeeded("api-login", request.getRemoteAddr());
            request.getSession(true);
            request.changeSessionId();
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            new HttpSessionSecurityContextRepository().saveContext(context, request, response);
            return ResponseEntity.ok(view((AccountPrincipal) authentication.getPrincipal()));
        } catch (org.springframework.security.core.AuthenticationException invalid) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorBody("Invalid username or password."));
        }
    }

    @GetMapping("/me")
    public UserView me(Authentication authentication) {
        return view((AccountPrincipal) authentication.getPrincipal());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Authentication authentication, HttpServletRequest request,
            HttpServletResponse response) {
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        return ResponseEntity.noContent().build();
    }

    private UserView view(AccountPrincipal principal) {
        var account = accounts.findById(principal.getUserId()).orElseThrow();
        Set<RoleCode> assigned = roles.findAllByUser_Id(account.getId()).stream()
                .map(row -> row.getRole().getCode()).collect(java.util.stream.Collectors.toSet());
        String role = assigned.stream().map(AuthApiController::wireRole)
                .max(Comparator.comparingInt(AuthApiController::roleRank)).orElse("EMPLOYEE");
        UUID employeeId = account.getEmployee() == null ? null : account.getEmployee().getId();
        return new UserView(account.getId(), account.getUsername(), account.getEmail(), employeeId, role);
    }

    private static String wireRole(RoleCode value) {
        return switch (value) {
            case DEPARTMENT_HEAD -> "DEPT_HEAD";
            case HR -> "HR_ADMIN";
            case MAYOR, VICE_MAYOR -> "APPROVER";
            default -> value.name();
        };
    }

    private static int roleRank(String role) {
        return switch (role) {
            case "SYSTEM_ADMIN" -> 6; case "HR_ADMIN" -> 5; case "APPROVER" -> 4;
            case "DEPT_HEAD" -> 3; case "EMPLOYEE" -> 1; default -> 0;
        };
    }

    public record LoginBody(String username, String password) {}
    public record CsrfView(String token) {}
    public record ErrorBody(String detail) {}
    public record UserView(UUID id, String username, String email,
            @com.fasterxml.jackson.annotation.JsonProperty("employee_id") UUID employeeId, String role) {}
}
