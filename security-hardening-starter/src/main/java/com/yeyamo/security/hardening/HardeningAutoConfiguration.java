package com.yeyamo.security.hardening;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.env.Environment;
import org.springframework.core.Ordered;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import jakarta.servlet.Filter;

@AutoConfiguration
@ConditionalOnClass(Filter.class)
@EnableConfigurationProperties(HardeningProperties.class)
@ConditionalOnProperty(prefix = "yeyamo.security", name = "enabled", havingValue = "true", matchIfMissing = true)
public class HardeningAutoConfiguration {

    /**
     * L'emetteur attendu a defaut de configuration, et c'est CELUI QUE
     * auth-service signe (correction B).
     *
     * <p><strong>Le defaut ferme.</strong> Ce repli valait
     * {@code https://auth.yeyamo.internal} -- une valeur qui n'est emise nulle
     * part. auth-service pose {@code jwt.issuer=${JWT_ISSUER:yeyamo-auth}}
     * (cloud-conf-yeyamo/auth-service.properties:34). Tout service qui ne
     * recevait pas le document partage attendait donc un emetteur imaginaire et
     * refusait en 401 chaque jeton pourtant valide, signe du bon secret. Le repli
     * et la valeur deployee etant desormais la meme chaine, un document manquant
     * ne peut plus produire ce desaccord muet.</p>
     *
     * <p>Les deux cles restent facultatives a dessein : les rendre obligatoires
     * transformerait un document manquant en refus de demarrage pour TOUS les
     * services a la fois. Le secret, lui, est deja obligatoire --
     * {@code getRequiredProperty("jwt.secret")} ci-dessous --, et c'est lui qui
     * protege la signature.</p>
     */
    static final String DEFAULT_ISSUER = "yeyamo-auth";

    /** Deja identique a la valeur deployee ; nomme par symetrie. */
    static final String DEFAULT_AUDIENCE = "yeyamo-api";

    @Bean
    static BeanPostProcessor strictJwtDecoderPostProcessor(Environment environment) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!(bean instanceof JwtDecoder)
                        || !environment.getProperty("yeyamo.security.jwt-validation.enabled", Boolean.class, true)) {
                    return bean;
                }
                return StrictJwtDecoders.create(
                        environment.getRequiredProperty("jwt.secret"),
                        environment.getProperty("jwt.previous-secrets", ""),
                        environment.getProperty("jwt.jwk-set-uri", ""),
                        environment.getProperty("jwt.issuer", DEFAULT_ISSUER),
                        environment.getProperty("jwt.audience", DEFAULT_AUDIENCE));
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean(SecurityHardeningFilter.class)
    SecurityHardeningFilter securityHardeningFilter(HardeningProperties properties) {
        return new SecurityHardeningFilter(properties);
    }

    @Bean
    FilterRegistrationBean<SecurityHardeningFilter> securityHardeningFilterRegistration(
            SecurityHardeningFilter filter) {
        FilterRegistrationBean<SecurityHardeningFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.setName("yeyamoSecurityHardeningFilter");
        return registration;
    }

    @Bean
    @ConditionalOnMissingBean(InternalServiceTokenFilter.class)
    InternalServiceTokenFilter internalServiceTokenFilter(
            HardeningProperties properties,
            org.springframework.beans.factory.ObjectProvider<com.fasterxml.jackson.databind.ObjectMapper> objectMapperProvider) {
        return new InternalServiceTokenFilter(properties, objectMapperProvider.getIfAvailable());
    }

    @Bean
    FilterRegistrationBean<InternalServiceTokenFilter> internalServiceTokenFilterRegistration(
            InternalServiceTokenFilter filter) {
        FilterRegistrationBean<InternalServiceTokenFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        registration.setName("yeyamoInternalServiceTokenFilter");
        return registration;
    }
}
