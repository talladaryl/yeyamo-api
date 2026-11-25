package com.yeyamo_mobile.api.booking_service.infrastructure.client;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Les noms affichés des clients d'un créneau.
 *
 * <p>Le partenaire doit lire « Awa Mbarga », pas
 * « 7f3c9e18-4a21-4b77-9c02-5d8e6b1f0a44 ». C'est le même résolveur d'identités que
 * celui employé par ticket-service en P4b —
 * {@code PartnerTicketController.staffResponse}, qui appelle
 * {@code GET /api/v1/users/{id}} de user-service avec le jeton de l'appelant et retient
 * {@code displayName} — ramené ici dans une classe à lui, parce que P5 en a besoin pour
 * une liste entière et non pour une ligne.</p>
 *
 * <p><strong>Par lot, et borné.</strong> Les identifiants sont dédupliqués avant
 * l'appel, et le nombre de lectures est plafonné : un créneau de deux cents couverts ne
 * doit pas provoquer deux cents requêtes. user-service n'expose aucune route de lecture
 * groupée ({@code UserProfileController} n'a que {@code /{id}} et la recherche), d'où
 * une lecture par identifiant distinct.</p>
 *
 * <p><strong>Ce qui n'est jamais rendu.</strong> Ni l'identifiant du compte, ni
 * l'adresse e-mail. Quand user-service ne répond pas, le nom devient
 * « Client » suivi des quatre derniers caractères de la <em>référence de
 * réservation</em> — une donnée que le partenaire a déjà sous les yeux, et qui ne dit
 * rien du compte.</p>
 */
@Component
public class ParticipantIdentityResolver {
    private static final Logger log = LoggerFactory.getLogger(ParticipantIdentityResolver.class);

    /** Au-delà, les noms restants retombent sur la référence. */
    private static final int MAXIMUM_LOOKUPS = 60;

    private final RestClient users;

    public ParticipantIdentityResolver(
            @Value("${yeyamo.services.user-url:http://user-service:8080}") String baseUrl) {
        this.users = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory()).build();
    }

    /**
     * Les noms affichés, par identifiant de compte.
     *
     * @param authorization l'en-tête de l'appelant, transmis tel quel : la lecture d'un
     *     profil reste soumise aux règles de user-service, et n'est pas élargie par une
     *     route interne.
     * @return une carte qui ne contient que les noms réellement obtenus. L'appelant
     *     décide du repli, parce que lui seul connaît la référence de la réservation.
     */
    public Map<String, String> displayNames(Collection<String> userIds, String authorization) {
        Set<String> distinct = new LinkedHashSet<>(userIds);
        Map<String, String> names = new LinkedHashMap<>();
        if (authorization == null || authorization.isBlank()) {
            return names;
        }
        int lookups = 0;
        for (String userId : distinct) {
            if (lookups++ >= MAXIMUM_LOOKUPS) {
                log.warn("event=PARTICIPANT_NAMES_TRUNCATED requested={} resolved={}", distinct.size(), names.size());
                break;
            }
            resolve(userId, authorization).ifPresent(name -> names.put(userId, name));
        }
        return names;
    }

    /**
     * Le repli : « Client » et les quatre derniers caractères de la référence.
     *
     * <p>Jamais l'identifiant du compte, même tronqué : une référence de réservation
     * n'identifie personne hors de ce créneau.</p>
     */
    public static String fallbackName(String reference) {
        if (reference == null || reference.isBlank()) {
            return "Client";
        }
        String trimmed = reference.trim();
        String suffix = trimmed.length() <= 4 ? trimmed : trimmed.substring(trimmed.length() - 4);
        return "Client " + suffix;
    }

    private java.util.Optional<String> resolve(String userId, String authorization) {
        try {
            UUID id = UUID.fromString(userId);
            Map<?, ?> profile = users.get()
                    .uri("/api/v1/users/{id}", id)
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .retrieve()
                    .body(Map.class);
            if (profile == null) {
                return java.util.Optional.empty();
            }
            Object displayName = profile.get("displayName");
            return displayName == null || displayName.toString().isBlank()
                    ? java.util.Optional.empty()
                    : java.util.Optional.of(displayName.toString());
        } catch (IllegalArgumentException notAUuid) {
            // Un identifiant de compte qui n'est pas un UUID : rien a lire.
            return java.util.Optional.empty();
        } catch (RuntimeException failure) {
            // user-service muet : la liste reste lisible avec le repli. Une liste de
            // participants ne doit pas echouer parce qu'un nom manque.
            log.warn("event=PARTICIPANT_NAME_UNAVAILABLE reason={}", failure.getClass().getSimpleName());
            return java.util.Optional.empty();
        }
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(2));
        return factory;
    }
}
