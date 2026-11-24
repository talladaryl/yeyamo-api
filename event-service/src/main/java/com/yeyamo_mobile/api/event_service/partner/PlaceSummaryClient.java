package com.yeyamo_mobile.api.event_service.partner;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.event_service.exception.ApiException;

/**
 * Le lieu auquel un événement se rattache, lu chez place-service.
 *
 * <p>Seul un lieu <strong>publié</strong> est accepté : un lieu en attente de
 * validation, archivé ou suspendu ne doit pas apparaître comme le lieu d'un événement
 * visible. L'événement <strong>recopie</strong> ensuite nom, adresse et coordonnées,
 * pour qu'il reste affichable même si place-service est momentanément muet.</p>
 */
@Component
public class PlaceSummaryClient {
    private static final Logger log = LoggerFactory.getLogger(PlaceSummaryClient.class);

    private final RestClient client;
    private final String internalToken;

    public PlaceSummaryClient(@Value("${yeyamo.services.place-service.url:http://place-service:8080}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /**
     * Le lieu publié désigné par cet identifiant.
     *
     * @throws ApiException 422 {@code EVENT_PLACE_INVALID} si le lieu n'existe pas ou
     *     n'est pas publié, 503 {@code DEPENDENCY_UNAVAILABLE} si place-service ne
     *     répond pas — jamais une acceptation à l'aveugle.
     */
    public PlaceSummary requirePublished(UUID placeId) {
        PlaceSummary summary = find(placeId).orElseThrow(this::invalid);
        if (!"PUBLISHED".equals(summary.status())) {
            throw invalid();
        }
        return summary;
    }

    private Optional<PlaceSummary> find(UUID placeId) {
        if (internalToken == null || internalToken.isBlank()) {
            throw unavailable();
        }
        try {
            return Optional.ofNullable(client.get()
                    .uri("/internal/places/{id}/summary", placeId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(PlaceSummary.class));
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound notFound) {
            // Un lieu inexistant est un refus, pas une panne.
            return Optional.empty();
        } catch (RuntimeException failure) {
            log.warn("event=PLACE_SUMMARY_UNAVAILABLE placeId={} reason={}", placeId,
                    failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private ApiException invalid() {
        return new ApiException("EVENT_PLACE_INVALID",
                "Ce lieu n'est pas disponible", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    private ApiException unavailable() {
        return new ApiException("DEPENDENCY_UNAVAILABLE",
                "Le service des lieux est momentanement indisponible", HttpStatus.SERVICE_UNAVAILABLE);
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    public record PlaceSummary(UUID id, String name, String address, String city, String countryCode,
            Double latitude, Double longitude, String status) {}
}
