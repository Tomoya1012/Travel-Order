package gov.lgu.hrmis.security;

import jakarta.servlet.DispatcherType;
import gov.lgu.hrmis.employee.service.EmployeeAccess;
import gov.lgu.hrmis.identity.service.AccountAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import java.util.List;
import java.util.function.Supplier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.StringUtils;

/** Session authentication with explicit access only to implemented application routes. */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfiguration {

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationConfiguration authenticationConfiguration,
            SessionAccountService sessionAccounts, EmployeeAccess employeeAccess, LoginAttemptThrottle throttle)
            throws Exception {
        return http
                .cors(cors -> {})
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                .exceptionHandling(errors -> errors
                        .defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), new AntPathRequestMatcher("/api/v1/**"))
                        .defaultAuthenticationEntryPointFor(
                                new LoginUrlAuthenticationEntryPoint("/login"), AnyRequestMatcher.INSTANCE))
                // Use the single global provider; a second local registration retries failed passwords.
                .authenticationManager(authenticationConfiguration.getAuthenticationManager())
                .addFilterBefore(new SessionAccountFilter(sessionAccounts), AuthorizationFilter.class)
                .addFilterBefore(new LoginThrottleFilter(throttle), org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/v1/auth/login", "/api/v1/auth/csrf").permitAll()
                        .requestMatchers("/api/v1/auth/me", "/api/v1/auth/logout").authenticated()
                        .requestMatchers("/api/v1/**").authenticated()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness", "/login", "/css/**", "/vendor/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/images/**", "/js/app-shell.js").permitAll()
                        .requestMatchers("/accounts/new").hasRole("SYSTEM_ADMIN")
                        .requestMatchers("/accounts/*/edit", "/admin/signing-authorities", "/admin/signing-authorities/**",
                                "/admin/leave-types", "/admin/leave-types/**").hasRole("SYSTEM_ADMIN")
                        .requestMatchers("/hr-form6-configuration", "/hr-form6-configuration/**").hasRole("HR")
                        .requestMatchers("/leave-credits", "/leave-credits/**").hasRole("HR")
                        .requestMatchers("/work-schedules", "/work-schedules/**", "/schedule-assignments", "/schedule-assignments/**",
                                "/official-calendar", "/official-calendar/**").hasAnyRole("HR", "SYSTEM_ADMIN")
                        .requestMatchers("/leave-calculations/**").hasRole("HR")
                        .requestMatchers("/my/leave", "/my/leave/**").hasRole("EMPLOYEE")
                        .requestMatchers("/department-head/leave", "/department-head/leave/**").hasRole("DEPARTMENT_HEAD")
                        .requestMatchers("/approving-authority/leave", "/approving-authority/leave/**").hasAnyRole("MAYOR", "VICE_MAYOR")
                        .requestMatchers("/hr-certification/leave", "/hr-certification/leave/**").hasRole("HR")
                        .requestMatchers("/leave-intake-readiness", "/leave-intake-readiness/**").hasRole("HR")
                        .requestMatchers(HttpMethod.GET, "/leave-operations/issues", "/leave-operations/intake").hasAnyRole("HR", "SYSTEM_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/js/**").authenticated()
                        .requestMatchers("/accounts", "/accounts/*/reset").hasAnyRole("HR", "SYSTEM_ADMIN")
                        .requestMatchers("/account/password").authenticated()
                        .requestMatchers("/employees", "/employees/**")
                            .access((authentication, context) -> new AuthorizationDecision(employeeAccess.canMaintain(authentication.get())))
                        .requestMatchers("/admin/departments", "/admin/departments/**",
                                "/admin/positions", "/admin/positions/**").hasRole("SYSTEM_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/").authenticated()
                        .anyRequest().denyAll())
                .formLogin(login -> login.loginPage("/login")
                        .loginProcessingUrl("/login")
                        .successHandler((request,response,authentication)->{
                            throttle.succeeded(authentication.getName(),request.getRemoteAddr());
                            response.sendRedirect(request.getContextPath()+"/");
                        })
                        .failureUrl("/login?error"))
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
                .requestCache(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; object-src 'none'; frame-ancestors 'none'; "
                                        + "base-uri 'self'; form-action 'self'"))
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of("http://localhost:5173", "http://127.0.0.1:5173"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "Accept"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/**", configuration);
        return source;
    }

    private static final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {
        private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
        private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> deferredToken) {
            xor.handle(request, response, deferredToken);
            deferredToken.get();
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
            String header = request.getHeader(token.getHeaderName());
            return StringUtils.hasText(header) ? plain.resolveCsrfTokenValue(request, token)
                    : xor.resolveCsrfTokenValue(request, token);
        }
    }

    @Bean
    AccountAccess accountAccess() { return new AccountAccess(); }

    @Bean
    LoginAttemptThrottle loginAttemptThrottle() { return new LoginAttemptThrottle(); }

    @Bean
    EmployeeAccess employeeAccess(@Value("${hrmis.employee.maintenance-roles:HR,SYSTEM_ADMIN}") String roles) {
        return new EmployeeAccess(roles);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
