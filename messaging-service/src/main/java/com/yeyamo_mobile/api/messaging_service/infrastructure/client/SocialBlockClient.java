package com.yeyamo_mobile.api.messaging_service.infrastructure.client;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;

/**
 * Le blocage entre comptes, lu a sa source : user-service (T2-A 2.2).
 *
 * <p><strong>L'incoherence corrigee.</strong> En production, auth 55 bloque
 * auth 5 depuis le 8 decembre. L'abonnement etait bien refuse -- 403
 * {@code CANNOT_FOLLOW_BLOCKED_USER}, et c'etait juste -- mais la messagerie
 * laissait les deux comptes continuer d'echanger. Le blocage de
 * {@code ConversationBlockEntity} est une autre chose : il ne vaut que DANS un
 * groupe, pose par un administrateur, et ne dit rien du blocage entre
 * comptes.</p>
 *
 * <p><strong>Une seule source de verite.</strong> Aucune projection locale, et
 * aucune table de plus : la route interne
 * {@code GET /internal/users/social/hidden} existe deja et sert deja a
 * content-service pour les vues d'une story. La regle reste donc ecrite une
 * seule fois, dans {@code BlockPolicy}.</p>
 *
 * <p><strong>Refus ferme.</strong> Une verification impossible refuse l'envoi --
 * {@code BLOCKS_UNAVAILABLE}, deja rendu en 503 par
 * {@code ApiExceptionHandler}. Laisser passer en cas de panne rendrait le
 * blocage contournable en attendant la bonne seconde.</p>
 *
 * <p>Delais courts : la messagerie est un chemin chaud, et la panne du voisin ne
 * doit pas devenir la notre.</p>
 */
@Component
public class SocialBlockClient {
    private static final Logger log = LoggerFactory.getLogger(SocialBlockClient.class);

    private final RestClient client;
    private final String internalToken;

    @Autowired
    public SocialBlockClient(
            @Value("${yeyamo.user-service.base-url:http://user-service:8086}") String userServiceUrl,
            @Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String internalToken,
            @Value("${yeyamo.user-service.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${yeyamo.user-service.read-timeout-ms:2000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(300, readTimeoutMs)));
        this.client = RestClient.builder().baseUrl(userServiceUrl).requestFactory(factory).build();
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    /** Pour les tests : un client deja construit. */
    public SocialBlockClient(RestClient client, String internalToken) {
        this.client = client;
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    /**
     * Refuse l'echange si l'un des deux comptes bloque l'autre, dans un sens ou
     * dans l'autre.
     *
     * <p>Le message est volontairement NEUTRE et identique dans les deux sens :
     * « Vous ne pouvez pas echanger avec ce compte. » Dire lequel des deux a
     * bloque revelerait une decision qui ne regarde pas celui qui la subit.</p>
     */
    public void requireNotBlocked(String oneAuthUserId, String otherAuthUserId) {
        if (oneAuthUserId == null || otherAuthUserId == null) return;
        if (oneAuthUserId.equals(otherAuthUserId)) return;
        if (hiddenFor(oneAuthUserId).contains(otherAuthUserId)) {
            log.info("event=MESSAGING_BLOCKED_REFUSAL");
            throw new MessagingException("MESSAGING_BLOCKED",
                    "Vous ne pouvez pas échanger avec ce compte.");
        }
    }

    /** Les comptes masques pour celui-ci : ceux qu'il bloque, et ceux qui le bloquent. */
    private List<String> hiddenFor(String authUserId) {
        if (internalToken.isBlank()) {
            log.error("event=MESSAGING_INTERNAL_TOKEN_MISSING target=user-service");
            throw new MessagingException("BLOCKS_UNAVAILABLE",
                    "La vérification des blocages est momentanément indisponible");
        }
        try {
            List<String> hidden = client.get()
                    .uri(builder -> builder.path("/internal/users/social/hidden")
                            .queryParam("authUserId", authUserId).build())
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<String>>() { });
            return hidden == null ? List.of() : hidden;
        } catch (RuntimeException unavailable) {
            log.warn("event=MESSAGING_BLOCKS_UNAVAILABLE errorType={}", unavailable.getClass().getSimpleName());
            throw new MessagingException("BLOCKS_UNAVAILABLE",
                    "La vérification des blocages est momentanément indisponible");
        }
    }
}
