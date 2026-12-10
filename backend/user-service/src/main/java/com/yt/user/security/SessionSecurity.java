package com.yt.user.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

import javax.servlet.DispatcherType;
import javax.servlet.http.HttpServletRequest;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SessionSecurity {
    private static final DefaultBearerTokenResolver BEARER_TOKENS = new DefaultBearerTokenResolver();

    // Implements: [REQ-01] [AC-25], plan §3 stateless session routes and no-store responses.
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    SecurityFilterChain sessionSecurityFilterChain(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeRequests(requests -> requests
                        .requestMatchers(request -> request.getDispatcherType() == DispatcherType.ERROR).permitAll()
                        .antMatchers(HttpMethod.GET, "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .antMatchers(HttpMethod.POST, "/api/session", "/api/scopes/*/access/accounts").permitAll()
                        .antMatchers(HttpMethod.GET, "/api/scopes/*/access/accounts", "/api/scopes/*/access/audit", "/api/scopes/*/access/login-audit").permitAll()
                        .antMatchers(HttpMethod.PUT, "/api/scopes/*/access/accounts/*").permitAll()
                        .antMatchers(HttpMethod.GET, "/api/session").permitAll()
                        .antMatchers(HttpMethod.DELETE, "/api/session").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    // Implements: [REQ-01] [AC-25] read only the Bearer token from the Authorization header.
    public static String bearerToken(HttpServletRequest request) {
        String token = BEARER_TOKENS.resolve(request);
        if (token == null) {
            throw new BadCredentialsException("Missing session token");
        }
        return token;
    }
}
