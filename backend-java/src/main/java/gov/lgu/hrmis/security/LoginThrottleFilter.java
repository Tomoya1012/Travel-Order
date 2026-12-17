package gov.lgu.hrmis.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

final class LoginThrottleFilter extends OncePerRequestFilter {
    private final LoginAttemptThrottle throttle;
    LoginThrottleFilter(LoginAttemptThrottle throttle){this.throttle=throttle;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        String path=request.getRequestURI();
        if("POST".equals(request.getMethod())&&(request.getContextPath()+"/login").equals(path)
            &&!throttle.allow(request.getParameter("username"),request.getRemoteAddr())){
            response.sendRedirect(request.getContextPath()+"/login?error");return;
        }
        if("POST".equals(request.getMethod())&&(request.getContextPath()+"/api/v1/auth/login").equals(path)
            &&!throttle.allow("api-login",request.getRemoteAddr())){
            response.setStatus(429);
            response.setContentType("application/json");response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"detail\":\"Too many login attempts. Try again later.\"}");return;
        }
        chain.doFilter(request,response);
    }
}
