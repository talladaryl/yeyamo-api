package com.yeyamo_mobile.api.booking_service.infrastructure.security;

import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain security(HttpSecurity http, JwtRolesConverter roles) throws Exception {
        return http.csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers("/api/v1/activities/**", "/api/v1/activities").authenticated()
                        // La lecture publique des offres : authentifiee comme celle des
                        // creneaux. Les offres des partenaires non approuves sont exclues
                        // dans la requete, pas par la securite.
                        .requestMatchers("/api/v1/offers/**", "/api/v1/offers").authenticated()
                        .requestMatchers("/api/v1/booking-management/bookings/**", "/api/v1/booking-management/bookings").hasAnyRole("ADMIN", "SUPER_ADMIN", "SUPPORT")
                        .requestMatchers("/api/v1/booking-management/**").hasAnyRole("ADMIN", "PARTNER")
                        .requestMatchers("/api/v1/bookings/**").authenticated()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(roles)))
                .build();
    }

    @Bean
    JwtDecoder decoder(@Value("${jwt.secret}") String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 bytes");
        }
        return NimbusJwtDecoder.withSecretKey(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")).build();
    }

    @Bean
    JwtRolesConverter roles() {
        return new JwtRolesConverter();
    }

    static final class JwtRolesConverter implements Converter<Jwt, AbstractAuthenticationToken> {
        public AbstractAuthenticationToken convert(Jwt jwt) {
            List<String> roles = new ArrayList<>();
            var many = jwt.getClaimAsStringList("roles");
            if (many != null) roles.addAll(many);
            var one = jwt.getClaimAsString("role");
            if (one != null && !one.isBlank()) roles.add(one);
            Collection<GrantedAuthority> a = roles.stream()
                    .map(r -> r.startsWith("ROLE_") ? r : "ROLE_" + r)
                    .distinct()
                    .map(SimpleGrantedAuthority::new)
                    .map(GrantedAuthority.class::cast)
                    .toList();
            return new JwtAuthenticationToken(jwt, a, jwt.getSubject());
        }
    }
}
