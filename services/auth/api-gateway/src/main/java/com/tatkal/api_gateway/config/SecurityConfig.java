package com.tatkal.api_gateway.config;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;

import reactor.core.publisher.Flux;
import com.tatkal.api_gateway.exception.CustomAuthenticationEntryPoint;
import com.tatkal.api_gateway.exception.CustomAccessDeniedHandler;
import org.springframework.security.config.web.server.ServerHttpSecurity;

@Configuration
public class SecurityConfig {

        @Bean
        public ReactiveJwtAuthenticationConverter jwtAuthenticationConverter() {

                ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();

                Converter<Jwt, Flux<GrantedAuthority>> authoritiesConverter = jwt -> {

                        List<String> roles = jwt.getClaimAsStringList("roles");

                        if (roles == null) {
                                return Flux.empty();
                        }

                        return Flux.fromIterable(roles)
                                        .map(role -> new SimpleGrantedAuthority("ROLE_" + role));
                };

                converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);

                return converter;
        }

        @Bean
        public SecurityWebFilterChain securityWebFilterChain(
                        ServerHttpSecurity http,
                        ReactiveJwtAuthenticationConverter jwtAuthenticationConverter,
                        CustomAuthenticationEntryPoint customAuthenticationEntryPoint,
                        CustomAccessDeniedHandler customAccessDeniedHandler) {

                return http
                                .csrf(csrf -> csrf.disable())
                                .exceptionHandling(exceptionHandling -> exceptionHandling
                                                .authenticationEntryPoint(customAuthenticationEntryPoint)
                                                .accessDeniedHandler(customAccessDeniedHandler))

                                .authorizeExchange(exchange -> exchange

                                                // Public authentication endpoints
                                                .pathMatchers(HttpMethod.POST,
                                                                "/api/auth/register",
                                                                "/api/auth/login",
                                                                "/api/auth/refresh",
                                                                "/api/auth/logout")
                                                .permitAll()

                                                // Public JWKS endpoint
                                                .pathMatchers(HttpMethod.GET,
                                                                "/.well-known/jwks.json")
                                                .permitAll()

                                                // Public health endpoint
                                                .pathMatchers(HttpMethod.GET,
                                                                "/actuator/health",
                                                                "/actuator/health/**")
                                                .permitAll()

                                                // Only ADMIN can access admin APIs
                                                .pathMatchers("/api/admin/**")
                                                .hasRole("ADMIN")

                                                // Everything else requires authentication
                                                .anyExchange().authenticated())

                                // Enable JWT validation and role conversion
                                .oauth2ResourceServer(
                                                oauth2 -> oauth2
                                                                .authenticationEntryPoint(customAuthenticationEntryPoint)
                                                                .accessDeniedHandler(customAccessDeniedHandler)
                                                                .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                                                                jwtAuthenticationConverter)))

                                .build();
        }
}