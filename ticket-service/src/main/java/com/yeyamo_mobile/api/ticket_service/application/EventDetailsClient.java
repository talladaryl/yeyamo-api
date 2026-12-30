package com.yeyamo_mobile.api.ticket_service.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Ce que ticket-service a besoin de savoir d'un événement : sa capacité, son
 * partenaire, sa date de début et son pays.
 *
 * <p>Le partenaire et la capacité viennent <strong>toujours</strong> d'ici, jamais du
 * client : un partenaire ne doit pas pouvoir configurer la billetterie d'un événement
 * qui n'est pas le sien en envoyant un identifiant choisi.</p>
 */
@Component
public class EventDetailsClient {
    private static final Logger log = LoggerFactory.getLogger(EventDetailsClient.class);

    private final RestClient client;
    private final String internalToken;

    public EventDetailsClient(@Value("${yeyamo.services.event-service.url:http://event-service:8085}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    public Optional<EventDetails> find(String eventId) {
        if (internalToken == null || internalToken.isBlank()) {
            log.warn("event=EVENT_DETAILS_NO_INTERNAL_TOKEN eventId={}", eventId);
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(client.get()
                    .uri("/internal/events/{id}/capacity", UUID.fromString(eventId))
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(EventDetails.class));
        } catch (RuntimeException failure) {
            log.warn("event=EVENT_DETAILS_UNAVAILABLE eventId={} reason={}", eventId, failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Leve {@link DependencyUnavailableException} plutôt que d'accepter à l'aveugle. */
    public EventDetails require(String eventId) {
        return find(eventId).orElseThrow(DependencyUnavailableException::new);
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    /** {@code capacity} est nul quand le partenaire n'a pas fixé de plafond global. */
    public record EventDetails(UUID eventId, Integer capacity, String partnerId, String ownerUserId,
            Instant startAt, Instant endAt, String countryCode, String title, UUID placeId,
            String locationName, String status, UUID coverMediaId) {}

    /** Une écriture dont la légalité dépend d'event-service, qui ne répond pas. */
    public static class DependencyUnavailableException extends RuntimeException {
        public DependencyUnavailableException() {
            super("L'evenement ne peut pas etre verifie : la modification n'a pas ete appliquee");
        }
    }
}
