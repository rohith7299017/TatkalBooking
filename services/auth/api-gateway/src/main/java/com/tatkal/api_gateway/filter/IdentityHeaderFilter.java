package com.tatkal.api_gateway.filter;

import java.util.List;

import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

@Component
public class IdentityHeaderFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(
            org.springframework.web.server.ServerWebExchange exchange,
            org.springframework.cloud.gateway.filter.GatewayFilterChain chain) {

        // Remove identity headers supplied by the client
        ServerHttpRequest request = exchange.getRequest()
                .mutate()
                .headers(headers -> {
                    headers.remove("X-User-Id");
                    headers.remove("X-User-Roles");
                })
                .build();

        // Create an updated exchange
        var updatedExchange = exchange.mutate()
                .request(request)
                .build();

        // Get authenticated JWT principal
        return updatedExchange.getPrincipal()
                .ofType(JwtAuthenticationToken.class)
                .map(authentication -> {

                    var jwt = authentication.getToken();

                    String userId = jwt.getSubject();

                    List<String> roles = jwt.getClaimAsStringList("roles");

                    String userRoles = roles == null
                            ? ""
                            : String.join(",", roles);

                    // Add trusted identity headers
                    ServerHttpRequest updatedRequest = updatedExchange.getRequest()
                            .mutate()
                            .headers(headers -> {
                                headers.set("X-User-Id", userId);
                                headers.set("X-User-Roles", userRoles);
                            })
                            .build();

                    return updatedExchange.mutate()
                            .request(updatedRequest)
                            .build();
                })
                .defaultIfEmpty(updatedExchange)
                .flatMap(chain::filter);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}