package com.ecommerce.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.Optional;

/**
 * Resolves rate-limit buckets by X-Customer-Id header when supplied, falling back to client IP.
 */
@Configuration
public class RateLimiterConfig {

    @Bean
    public KeyResolver customerOrIpKeyResolver() {
        return exchange -> {
            String customerId = exchange.getRequest().getHeaders().getFirst("X-Customer-Id");
            if (customerId != null && !customerId.isBlank()) {
                return Mono.just("customer:" + customerId.trim());
            }
            String ip = Optional.ofNullable(exchange.getRequest().getRemoteAddress())
                    .map(InetSocketAddress::getAddress)
                    .map(addr -> addr.getHostAddress())
                    .orElse("anonymous");
            return Mono.just("ip:" + ip);
        };
    }
}
