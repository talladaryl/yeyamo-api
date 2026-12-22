package com.yeyamo_mobile.api.content_service.infrastructure.client;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import com.yeyamo_mobile.api.content_service.application.ContentException;

/**
 * Client HTTP pour communiquer avec user-service.
 * Utilisé pour récupérer la liste des comptes suivis (following).
 */
@Component
public class UserServiceClient {
    
    private static final Logger log = LoggerFactory.getLogger(UserServiceClient.class);
    
    private final RestTemplate restTemplate;
    private final String userServiceBaseUrl;
    private final String internalToken;

    public UserServiceClient(
            RestTemplate restTemplate,
            @Value("${yeyamo.user-service.base-url:http://localhost:8086}") String userServiceBaseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.restTemplate = restTemplate;
        this.userServiceBaseUrl = userServiceBaseUrl;
        this.internalToken = internalToken == null ? "" : internalToken;
    }

    /**
     * Les comptes a masquer dans les listes de cet utilisateur : ceux qu'il a
     * bloques, et ceux qui l'ont bloque (C5 K4).
     *
     * <p>Appelle {@code GET /internal/users/social/hidden}, derriere le jeton de
     * service interne. Rien n'est rattrape ici : un echec de cet appel doit
     * remonter, sinon la liste des vues afficherait justement les comptes que
     * l'auteur a bloques. {@code GlobalExceptionHandler} le rend en
     * {@code 503 UPSTREAM_UNAVAILABLE}.</p>
     */
    public List<String> getHiddenAccountIds(String authUserId) {
        if (internalToken.isBlank()) {
            /*
             * CP 3.3. C'etait un IllegalStateException, que GlobalExceptionHandler
             * rend en 400 INVALID_POST_OPERATION -- avec « INTERNAL_SERVICE_TOKEN_REQUIRED »
             * pour message. Un jeton de service absent est une faute de
             * CONFIGURATION du serveur, jamais une requete invalide : la personne
             * ne pouvait rien y faire, et l'application n'avait aucun code
             * traduisible a montrer. C'est 503, et le detail reste au journal.
             */
            log.error("event=CONTENT_INTERNAL_TOKEN_MISSING target=user-service");
            throw new ContentException("UPSTREAM_UNAVAILABLE",
                    "Un service nécessaire est momentanément indisponible");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Token", internalToken);
        ResponseEntity<List<String>> response = restTemplate.exchange(
                userServiceBaseUrl + "/internal/users/social/hidden?authUserId={authUserId}",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                new ParameterizedTypeReference<List<String>>() {},
                authUserId);
        List<String> hidden = response.getBody() == null ? List.of() : response.getBody();
        // Le nombre, jamais les identifiants : une liste de blocages est une donnee personnelle.
        log.info("event=CONTENT_HIDDEN_ACCOUNTS_RESOLVED count={}", hidden.size());
        return hidden;
    }

    /**
     * Récupère les IDs des utilisateurs suivis par l'utilisateur donné.
     * Appelle GET /api/v1/users/social/following de user-service.
     * 
     * @param userId ID de l'utilisateur
     * @return Liste des IDs des comptes suivis (vide si erreur)
     */
    public List<String> getFollowingIds(String userId, String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            log.warn("Cannot resolve followed story authors without the viewer bearer token");
            return List.of();
        }
        try {
            String url = userServiceBaseUrl + "/api/v1/users/social/following/content-author-ids";
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(bearerToken);
            
            // Note: En production, il faudrait propager le JWT Bearer token
            // Pour l'instant, on suppose que user-service accepte les appels internes
            
            ResponseEntity<List<String>> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                new ParameterizedTypeReference<List<String>>() {}
            );
            
            List<String> authorIds = response.getBody() == null ? List.of() : response.getBody();
            log.info("event=STORY_FOLLOWING_RESOLUTION viewerAuthId={} followedAuthorCount={} status=SUCCESS", userId, authorIds.size());
            return authorIds;
            
        } catch (Exception e) {
            log.warn("event=STORY_FOLLOWING_RESOLUTION viewerAuthId={} followedAuthorCount=0 status=FAILED errorType={}", userId, e.getClass().getSimpleName());
            // En cas d'erreur, retourner une liste vide plutôt que de faire échouer la requête
            return List.of();
        }
    }

    public List<String> getFollowingIds(String userId) { return List.of(); }

    // DTOs internes pour le mapping de la réponse
}
