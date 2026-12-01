package com.yeyamo.security.hardening.payments;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Branche le garde {@link RequiresPayments} dans chaque service qui depend du starter.
 *
 * <p>Enregistre sans condition de propriete, et c'est voulu : l'intercepteur est inerte
 * quand {@code yeyamo.payments.enabled} est vrai — il ne lit meme pas les annotations. Le
 * conditionner sur le drapeau obligerait a redemarrer pour l'activer, ce qui est deja le
 * cas, mais surtout rendrait son absence indetectable : un service ou l'auto-configuration
 * ne s'applique pas ressemblerait a un service ou les paiements sont ouverts.</p>
 *
 * <p>{@code yeyamo.payments.enabled} est servi par
 * {@code cloud-conf-yeyamo/application.properties}, donc par les 40 modules a la fois :
 * {@code yeyamo.payments.enabled=${PAYMENTS_ENABLED:false}}. Le defaut {@code false} est
 * le bon sens de l'erreur — une variable oubliee ferme le paiement au lieu de l'ouvrir.</p>
 *
 * <p>L'intercepteur s'applique a {@code /**} parce que c'est <strong>l'annotation</strong>
 * qui decide, pas le chemin. Restreindre le motif ici reintroduirait exactement la
 * devinette que l'annotation existe pour eviter.</p>
 */
@AutoConfiguration
@ConditionalOnClass(WebMvcConfigurer.class)
public class PaymentsGuardAutoConfiguration {

    @Bean
    WebMvcConfigurer yeyamoPaymentsGuardConfigurer(
            @Value("${yeyamo.payments.enabled:false}") boolean paymentsEnabled,
            ObjectProvider<ObjectMapper> objectMapperProvider) {

        RequiresPaymentsInterceptor interceptor =
                new RequiresPaymentsInterceptor(paymentsEnabled, objectMapperProvider.getIfAvailable());

        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(interceptor).addPathPatterns("/**");
            }
        };
    }
}
