package com.yeyamo_mobile.api.event_service.partner;

import java.time.Duration;
import java.util.List;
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
 * Le résumé de billetterie d'un événement, lu chez ticket-service par sa route
 * interne.
 *
 * <p>Deux usages, deux comportements, et c'est délibéré : une <strong>écriture</strong>
 * qui a besoin du résumé est <strong>refusée</strong> quand il est indisponible —
 * accepter à l'aveugle laisserait changer la date d'un événement déjà vendu —, tandis
 * qu'une <strong>lecture</strong> se contente de ne pas afficher le nombre vendu.</p>
 */
@Component
public class TicketSummaryClient {
    private static final Logger log = LoggerFactory.getLogger(TicketSummaryClient.class);

    private final RestClient client;
    private final String internalToken;

    public TicketSummaryClient(@Value("${yeyamo.services.ticket-service.url:http://ticket-service:8080}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.internalToken = internalToken;
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /** Le résumé, ou vide quand ticket-service ne répond pas. */
    public Optional<Summary> find(UUID eventId) {
        if (internalToken == null || internalToken.isBlank()) {
            // Fermé par défaut : sans jeton, aucun appel interne n'est tenté.
            log.warn("event=TICKET_SUMMARY_NO_INTERNAL_TOKEN eventId={}", eventId);
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(client.get()
                    .uri("/internal/tickets/events/{eventId}/summary", eventId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Summary.class));
        } catch (RuntimeException failure) {
            log.warn("event=TICKET_SUMMARY_UNAVAILABLE eventId={} reason={}", eventId, failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /**
     * Le résumé, ou un refus. À utiliser avant toute écriture dont la légalité dépend
     * des ventes.
     */
    public Summary require(UUID eventId) {
        return find(eventId).orElseThrow(() -> new ApiException("DEPENDENCY_UNAVAILABLE",
                "La billetterie est momentanement indisponible : la modification n'a pas ete appliquee",
                HttpStatus.SERVICE_UNAVAILABLE));
    }

    /** Un delai court : une ecriture ne doit pas attendre une billetterie muette. */
    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(3));
        return factory;
    }

    public record TypeQuantity(UUID typeId, int quantityTotal, long issued, boolean active) {}

    public record Summary(String eventId, int activeTypeCount, long issuedCount, List<TypeQuantity> typeQuantities,
            int totalQuantity) {

        /** Vrai dès qu'un billet est émis, payé ou gratuit. */
        public boolean hasSales() {
            return issuedCount > 0;
        }
    }
}
