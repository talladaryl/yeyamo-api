package com.yeyamo_mobile.api.ticket_service.infrastructure.config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;


import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

import com.yeyamo.security.hardening.StrictJwtDecoders;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {
    
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthoritiesConverter authorities) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> 
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .authorizeHttpRequests(auth -> auth
                // Public endpoints
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
                .requestMatchers("/internal/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/tickets/events/*/types").permitAll()
                .requestMatchers("/api/v1/admin/events/**").hasAnyRole("ADMIN","SUPER_ADMIN")
                
                // User ticket operations
                .requestMatchers(HttpMethod.POST, "/api/v1/tickets/hold").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/v1/tickets/orders").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/tickets/my-**").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/tickets/*/qr").authenticated()
                
                // Scan operations (staff only)
                // La decision d'autoriser un scan appartient a ScanService, qui verifie
                // le partenaire proprietaire et les affectations actives. Le scope
                // `ticket:scan` n'est accorde par aucun role (RoleAuthorities), donc
                // l'exiger ici fermait la route a tout le monde.
                .requestMatchers(HttpMethod.POST, "/api/v1/tickets/scan").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/tickets/scans/**").authenticated()
                
                // Partner operations
                .requestMatchers("/api/v1/tickets/partner/**").hasAuthority("SCOPE_partner")
                
                // All other requests require authentication
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 ->
                oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(authorities))
            );
        
        return http.build();
    }

    /**
     * Le decodeur, construit EXACTEMENT comme celui des autres services
     * (correction B).
     *
     * <p>Il etait fabrique ici a la main : un decodeur Nimbus nu, sans emetteur,
     * sans audience et sans rotation de secret. Il etait bien remplace a
     * chaud par {@code HardeningAutoConfiguration.strictJwtDecoderPostProcessor},
     * donc le comportement reel venait du starter -- mais la lecture du fichier
     * faisait croire le contraire, et la chaine effective n'etait ecrite nulle
     * part. L'appel est desormais explicite, comme dans campaign-service, et il
     * porte la rotation {@code jwt.previous-secrets}, que la version locale
     * ignorait.</p>
     *
     * <p>Aucun defaut de secret : {@code jwt.secret} n'a pas de repli, ni ici ni
     * dans {@code application.properties}. Sans {@code JWT_SECRET}, le service ne
     * demarre pas.</p>
     */
    @Bean
    public JwtDecoder jwtDecoder(Environment environment) {
        String secret = environment.getRequiredProperty("jwt.secret");
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 bytes");
        }
        return StrictJwtDecoders.create(
                secret,
                environment.getProperty("jwt.previous-secrets", ""),
                environment.getProperty("jwt.jwk-set-uri", ""),
                environment.getProperty("jwt.issuer", "yeyamo-auth"),
                environment.getProperty("jwt.audience", "yeyamo-api"));
    }

    @Bean
    JwtAuthoritiesConverter jwtAuthoritiesConverter() {
        return new JwtAuthoritiesConverter();
    }

    static final class JwtAuthoritiesConverter implements Converter<Jwt, AbstractAuthenticationToken> {
        @Override
        public AbstractAuthenticationToken convert(Jwt jwt) {
            List<GrantedAuthority> authorities = new ArrayList<>();
            add(jwt.getClaimAsStringList("roles"), "ROLE_", authorities);
            add(jwt.getClaimAsStringList("scopes"), "SCOPE_", authorities);
            add(jwt.getClaimAsStringList("permissions"), "", authorities);
            return new JwtAuthenticationToken(jwt, authorities.stream().distinct().toList(), jwt.getSubject());
        }

        private void add(Collection<String> values, String prefix, List<GrantedAuthority> authorities) {
            if (values == null) return;
            values.stream().filter(value -> value != null && !value.isBlank())
                    .map(value -> value.startsWith(prefix) ? value : prefix + value)
                    .map(SimpleGrantedAuthority::new).forEach(authorities::add);
        }
    }
}
