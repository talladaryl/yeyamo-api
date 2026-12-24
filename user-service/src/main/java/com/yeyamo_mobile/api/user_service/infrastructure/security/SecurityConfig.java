package com.yeyamo_mobile.api.user_service.infrastructure.security;

import java.nio.charset.StandardCharsets;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // H1.1 - Les appels de service a service portent l'en-tete X-Internal-Token et
                        // PAS de jeton JWT. Sans cette regle, /internal/** tombait dans
                        // .anyRequest().authenticated() et Spring Security repondait 401 avant meme que
                        // InternalServiceTokenFilter puisse lire l'en-tete : le fil etait indisponible.
                        // permitAll ouvre la CHAINE DE SECURITE, pas la route : le filtre partage
                        // (HardeningAutoConfiguration:66, ordre HIGHEST_PRECEDENCE + 5) s'execute avant
                        // et refuse toute requete sans jeton interne valide. C'est la regle que portent
                        // deja les neuf autres services exposant des routes internes
                        // (event-service/SecurityConfig:27). La passerelle, elle, n'expose pas /internal/**.
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/users").permitAll()
                        .requestMatchers(RegexRequestMatcher.regexMatcher(HttpMethod.GET,
                                "^/api/v1/users/[0-9a-fA-F-]{36}$")).permitAll()
                        .requestMatchers(RegexRequestMatcher.regexMatcher(HttpMethod.GET,
                                "^/api/v1/users/social/[0-9a-fA-F-]{36}/stats$")).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> {}))
                .build();
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${jwt.secret}") String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 bytes");
        }
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return NimbusJwtDecoder.withSecretKey(key).build();
    }
}
