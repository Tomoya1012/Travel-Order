package gov.lgu.hrmis.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

/** Registered only in the security chain, after session context loading and before authorization. */
final class SessionAccountFilter extends OncePerRequestFilter {

    private final SessionAccountService accounts;
    private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();

    SessionAccountFilter(SessionAccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            if (!(authentication.getPrincipal() instanceof AccountPrincipal principal) || !accounts.isCurrent(principal)) {
                logout.logout(request, response, authentication);
            } else if (principal.isPasswordChangeRequired()) {
                String path = request.getRequestURI().substring(request.getContextPath().length());
                if (!path.equals("/account/password") && !path.equals("/logout")
                        && !path.startsWith("/css/") && !path.startsWith("/vendor/")) {
                    if (path.startsWith("/api/v1/")) {
                        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                        response.setContentType("application/json");
                        response.setCharacterEncoding("UTF-8");
                        response.getWriter().write("{\"detail\":\"Change your password before using the Leave API.\"}");
                        return;
                    }
                    response.sendRedirect(request.getContextPath() + "/account/password");
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }
}
