package com.yeyamo_mobile.api.auth_service.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationFilter jwtAuthenticationFilter)
            throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/api/v1/auth/register",
                                "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/oauth/google",
                                "/api/v1/auth/oauth/apple",
                                "/api/v1/auth/email/verification/request",
                                "/api/v1/auth/email/verification/confirm",
                                "/api/v1/auth/password/forgot",
                                "/api/v1/auth/password/reset",
                                /*
                                 * AP 4.2 : cette route etait DOCUMENTEE publique
                                 * (AccountDeletionController.reactivate) mais
                                 * absente de cette liste, donc attrapee par
                                 * `anyRequest().authenticated()` et rendue 401.
                                 * Elle est appelee apres une connexion REFUSEE,
                                 * sans session, avec le jeton a usage unique remis
                                 * dans la reponse 403 : annuler une suppression
                                 * pendant le delai de grace etait donc impossible.
                                 */
                                "/api/v1/auth/account/reactivate",
                                /*
                                 * AP 4.2 : le parcours public exige par Google Play.
                                 * Les deux routes sont ETEINTES par defaut
                                 * (yeyamo.account-deletion.web-enabled=false) et
                                 * rendent alors 404. Les ouvrir ici ne les active
                                 * pas : cela autorise seulement la requete a
                                 * atteindre le service, qui decide.
                                 */
                                "/api/v1/auth/account/deletion/web/request",
                                "/api/v1/auth/account/deletion/web/confirm"
                        ).permitAll()
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider(
            CustomUserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder
    ) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
