package com.yeyamo_mobile.api.messaging_service.infrastructure.client;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Reads the roster of an outing from event-service, which owns registrations.
 *
 * <p>Same shape as {@link PartnerIdentityClient}: a {@code WebClient} on an
 * {@code /internal/**} path, the shared {@code X-Internal-Token} header, and a
 * 3 s timeout.</p>
 *
 * <p>Unlike that client this one <b>never throws</b>: it answers
 * {@link Optional#empty()} on any failure. Both callers — creating a group from
 * a Kafka message, and resolving access — must keep working when event-service
 * is down, so the decision of what to do without a roster belongs to them, not
 * to an exception travelling up through a Kafka listener.</p>
 */
@Component
public class EventParticipantsClient {

    private static final Logger log = LoggerFactory.getLogger(EventParticipantsClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final WebClient webClient;
    private final String internalToken;

    @Autowired
    public EventParticipantsClient(
            @Autowired(required = false) WebClient.Builder webClientBuilder,
            // 8085 is event-service's real port; 8080 is the gateway's, and the
            // gateway does not route /internal/** at all.
            @Value("${yeyamo.services.event.url:http://event-service:8085}") String eventServiceUrl,
            @Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String internalToken
    ) {
        WebClient.Builder builder = webClientBuilder != null ? webClientBuilder : WebClient.builder();
        this.webClient = builder.baseUrl(eventServiceUrl).build();
        this.internalToken = internalToken != null ? internalToken.trim() : "";
    }

    public EventParticipantsClient(WebClient webClient, String internalToken) {
        this.webClient = webClient;
        this.internalToken = internalToken != null ? internalToken.trim() : "";
    }

    /** The outing's roster, or empty when event-service could not answer. */
    public Optional<Participants> fetch(UUID outingId) {
        if (outingId == null) return Optional.empty();
        try {
            Participants response = webClient.get()
                    .uri("/internal/events/{eventId}/participants", outingId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .bodyToMono(Participants.class)
                    .timeout(TIMEOUT)
                    .block();
            return Optional.ofNullable(response);
        } catch (Exception failure) {
            // Never the token, never the body: only why the roster is missing.
            log.warn("event=OUTING_PARTICIPANTS_FETCH_FAILED outingId={} reason={}",
                    outingId, failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public record Participants(String eventId, String organizerUserId, List<String> participantUserIds) {
        public List<String> participantUserIds() {
            return participantUserIds == null ? List.of() : participantUserIds;
        }
        public boolean isRegistered(String userId) {
            return userId != null && participantUserIds().contains(userId);
        }
        public boolean isOrganizer(String userId) {
            return userId != null && userId.equals(organizerUserId);
        }
    }
}
