package com.yeyamo_mobile.api.booking_service.infrastructure.client;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.booking_service.domain.BookingException;

/**
 * Le lieu auquel une offre se rattache, lu chez place-service.
 *
 * <p>Seul un lieu <strong>publié</strong> est accepté : un lieu en attente de
 * validation ou archivé ne doit pas apparaître comme le lieu d'une offre visible.
 * L'offre <strong>recopie</strong> ensuite nom, adresse et coordonnées, pour rester
 * affichable même si place-service se tait plus tard.</p>
 *
 * <p>Même route et même contrat que le client d'event-service (P4cd, palier 1) :
 * {@code GET /internal/places/{id}/summary}, en-tête {@code X-Internal-Token}.</p>
 */
@Component
public class PlaceSummaryClient {
    private static final Logger log = LoggerFactory.getLogger(PlaceSummaryClient.class);

    private final RestClient client;
    private final String internalToken;

    public PlaceSummaryClient(
            @Value("${yeyamo.services.place-service.url:${yeyamo.services.place-url:http://place-service:8080}}") String baseUrl,
            @Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /**
     * @throws BookingException 422 {@code OFFER_PLACE_INVALID} si le lieu n'existe pas
     *     ou n'est pas publié, 503 {@code DEPENDENCY_UNAVAILABLE} si place-service ne
     *     répond pas.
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
            return Optional.empty();
        } catch (RuntimeException failure) {
            log.warn("event=OFFER_PLACE_UNAVAILABLE placeId={} reason={}", placeId,
                    failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private BookingException invalid() {
        return new BookingException("OFFER_PLACE_INVALID", "Ce lieu n'est pas disponible");
    }

    private BookingException unavailable() {
        return new BookingException("DEPENDENCY_UNAVAILABLE",
                "Le service des lieux est momentanement indisponible");
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    public record PlaceSummary(UUID id, String name, String address, String city, String countryCode,
            Double latitude, Double longitude, String status) {}
}
