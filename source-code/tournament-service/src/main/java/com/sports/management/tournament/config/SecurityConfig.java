package com.sports.management.tournament.config;

import com.sports.management.tournament.security.JwtAuthenticationFilter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Public APIs (TH1 - TH7)
                        .requestMatchers(HttpMethod.GET, "/api/v1/tournaments/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/sports/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/competitions/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/instance-info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/metrics", "/actuator/metrics/**", "/actuator/prometheus").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()

                        // Protected APIs (TH5 RBAC)
                        .requestMatchers(HttpMethod.POST, "/api/v1/tournaments/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/tournaments/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/tournaments/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/tournaments/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/sports/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/sports/**").hasAuthority("ROLE_ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/sports/**").hasAuthority("ROLE_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/sports/**").hasAuthority("ROLE_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/competitions/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/competitions/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/competitions/**").hasAnyAuthority("ROLE_ORGANIZER", "ROLE_ADMIN")

                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"status\":401,\"message\":\"Full authentication is required to access this resource\"}");
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"status\":403,\"message\":\"Access Denied: You do not have permission to access this resource\"}");
                        })
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
