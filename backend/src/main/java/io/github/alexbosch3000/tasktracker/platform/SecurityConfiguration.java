package io.github.alexbosch3000.tasktracker.platform;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** One list of open paths for each port. Everything else is refused, so a path never answers on the wrong port. */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    @Order(1)
    SecurityFilterChain adminChain(HttpSecurity http, AdminPort port) {
        return onlyOpen(http.securityMatcher(port::received),
                "/actuator/health/**", "/actuator/info", "/actuator/prometheus");
    }

    @Bean
    @Order(2)
    SecurityFilterChain mainChain(HttpSecurity http) {
        return onlyOpen(http, "/healthz", "/readyz");
    }

    private static SecurityFilterChain onlyOpen(HttpSecurity http, String... paths) {
        return http
                .authorizeHttpRequests(requests -> requests
                        // The answer to a refused request is itself written by an error dispatch.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(paths).permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(refused -> refused.authenticationEntryPoint((request, response, e) -> {
                    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
                    response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
                }))
                // The token is in a header that no browser sends by itself: no session, so nothing to forge.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }
}
