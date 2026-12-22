package com.yeyamo_mobile.api.content_service.infrastructure.client;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

@Configuration
public class RestTemplateConfig {

    /**
     * Le client des appels internes, avec des delais courts (CP 3.3).
     *
     * <p>Il n'en avait AUCUN : {@code new RestTemplate()} attend indefiniment. Un
     * user-service qui accepte la connexion puis se tait bloquait donc la liste
     * des vues d'une story jusqu'au delai du systeme, en occupant un fil de
     * requete a chaque tentative -- la panne du voisin devenait la notre.</p>
     *
     * <p>Les planchers evitent qu'une valeur de configuration trop basse rende le
     * client inutilisable : un delai de 0 ms echouerait avant toute reponse.</p>
     */
    @Bean
    public RestTemplate restTemplate(
            @Value("${yeyamo.user-service.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${yeyamo.user-service.read-timeout-ms:2000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(300, readTimeoutMs)));
        return new RestTemplate(factory);
    }

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }
}
