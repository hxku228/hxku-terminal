package com.hxku_terminal.trading;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper mapper) throws Exception {
        var unauthorized = (org.springframework.security.web.AuthenticationEntryPoint) (request, response, error) -> {
            response.setStatus(401);
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(), ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED, "Токен доступа отсутствует или недействителен"));
        };
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth.requestMatchers("/actuator/health").permitAll()
                .requestMatchers(HttpMethod.GET, "/internal/v1/wallets/*/execution-info").access((authentication, context) -> {
                    boolean permitted = authentication.get() instanceof JwtAuthenticationToken jwt
                        && jwt.getToken().getAudience() != null
                        && jwt.getToken().getAudience().contains("trading-service")
                        && jwt.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_trading:wallet:read"));
                    return new AuthorizationDecision(permitted);
                })
                .anyRequest().authenticated())
            .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized)
                .accessDeniedHandler((request, response, error) -> {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                    mapper.writeValue(response.getOutputStream(), ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                        "Требуется сервисный токен с правом чтения данных исполнения кошелька"));
                }))
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> {}).authenticationEntryPoint(unauthorized))
            .build();
    }
}
