package com.yeyamo_mobile.api.content_service.infrastructure.client;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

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
    
    /**
     * Duree de fraicheur d'une decision d'acces (H1.2).
     *
     * <p>Un acces au contenu d'un auteur ne change pas d'une seconde a l'autre :
     * le garder cinq minutes evite un appel par visite de profil et, surtout,
     * permet de continuer a trancher quand user-service ne repond plus.</p>
     */
    static final Duration ACCESS_FRESH_FOR = Duration.ofMinutes(5);

    /** Plafond du cache de decisions : au-dela, les perimees partent. */
    static final int MAX_ACCESS_ENTRIES = 20_000;

    private final RestTemplate restTemplate;
    private final String userServiceBaseUrl;
    private final String internalToken;
    private final Supplier<Instant> clock;
    private final Map<String, AccessDecision> accessCache = new ConcurrentHashMap<>();

    // Deux constructeurs : Spring doit savoir lequel prendre, sans quoi il
    // cherche un constructeur sans argument et le contexte ne demarre plus.
    @org.springframework.beans.factory.annotation.Autowired
    public UserServiceClient(
            RestTemplate restTemplate,
            @Value("${yeyamo.user-service.base-url:http://localhost:8086}") String userServiceBaseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this(restTemplate, userServiceBaseUrl, internalToken, Instant::now);
    }

    /** Avec une horloge donnee : la fraicheur n'est verifiable qu'en avancant le temps. */
    UserServiceClient(RestTemplate restTemplate, String userServiceBaseUrl, String internalToken,
            Supplier<Instant> clock) {
        this.restTemplate = restTemplate;
        this.userServiceBaseUrl = userServiceBaseUrl;
        this.internalToken = internalToken == null ? "" : internalToken;
        this.clock = clock;
    }

    /** Une decision connue, et l'instant ou elle a ete obtenue. */
    private record AccessDecision(boolean allowed, Instant at) { }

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
     * Si ce spectateur peut voir le CONTENU de cet auteur (T2-A, contrôle 1).
     *
     * <p><strong>Le trou ferme.</strong> {@code GET /api/v1/posts/authors/{id}}
     * rendait les publications de N'IMPORTE QUEL auteur a n'importe quel compte
     * connecte. Tant que user-service refusait l'en-tete d'un profil prive d'un
     * 403, l'ecran s'arretait avant d'y arriver ; depuis que cet en-tete repond
     * 200 -- nomme, contenu ferme --, c'est au serveur de refuser le contenu, et
     * non a l'application de s'abstenir de le demander.</p>
     *
     * <p><strong>Refus FERME, mais plus de 503 (H1.2).</strong> Si la
     * verification est impossible, le contenu n'est pas rendu -- une liste rendue
     * par defaut montrerait justement ce qui doit rester ferme. Mais l'ECRAN,
     * lui, ne doit pas tomber : un 503 rendait la page de profil entiere
     * indisponible alors que son en-tete, servi par user-service, est nomme et
     * complet. La reponse devient donc « contenu ferme » et non « page en
     * erreur », et la derniere decision connue pour cette paire sert d'abord :
     * un profil visite il y a moins de cinq minutes continue de s'ouvrir
     * normalement pendant une panne.</p>
     *
     * <p>Les ECRITURES, elles, gardent leur refus ferme : accepter d'afficher un
     * contenu incomplet est acceptable, ecrire sans connaitre la regle ne l'est
     * pas. {@link #getHiddenAccountIds}, qui sert la liste des vues d'une story,
     * continue donc de remonter en {@code 503 UPSTREAM_UNAVAILABLE} : rendre
     * cette liste sans les exclusions montrerait a l'auteur des comptes qu'il a
     * bloques.</p>
     *
     * @param viewerAuthUserId nul pour une lecture anonyme : seul un profil
     *   public est alors ouvert.
     */
    public boolean canSeeAuthorContent(String viewerAuthUserId, String authorAuthUserId) {
        if (authorAuthUserId != null && authorAuthUserId.equals(viewerAuthUserId)) return true;
        if (internalToken.isBlank()) {
            log.error("event=CONTENT_INTERNAL_TOKEN_MISSING target=user-service");
            throw new ContentException("UPSTREAM_UNAVAILABLE",
                    "Un service nécessaire est momentanément indisponible");
        }
        String key = (viewerAuthUserId == null ? "" : viewerAuthUserId) + "|" + authorAuthUserId;
        Instant now = clock.get();
        AccessDecision known = accessCache.get(key);
        if (known != null && known.at().isAfter(now.minus(ACCESS_FRESH_FOR))) {
            return known.allowed();
        }
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Token", internalToken);
        try {
            ResponseEntity<ContentAccess> response = restTemplate.exchange(
                    userServiceBaseUrl + "/internal/users/social/content-access"
                            + "?viewerAuthUserId={viewerAuthUserId}&authorAuthUserId={authorAuthUserId}",
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    ContentAccess.class,
                    viewerAuthUserId == null ? "" : viewerAuthUserId,
                    authorAuthUserId);
            boolean allowed = response.getBody() != null && response.getBody().allowed();
            remember(key, allowed, now);
            // La decision, jamais les identifiants : qui lit quoi est une donnee personnelle.
            log.info("event=CONTENT_AUTHOR_ACCESS_RESOLVED allowed={}", allowed);
            return allowed;
        } catch (RuntimeException unavailable) {
            if (known != null) {
                log.warn("event=CONTENT_AUTHOR_ACCESS_DEGRADED level=cache ageSeconds={} allowed={} errorType={}",
                        Duration.between(known.at(), now).toSeconds(), known.allowed(),
                        unavailable.getClass().getSimpleName());
                return known.allowed();
            }
            log.warn("event=CONTENT_AUTHOR_ACCESS_DEGRADED level=closed errorType={}",
                    unavailable.getClass().getSimpleName());
            return false;
        }
    }

    private void remember(String key, boolean allowed, Instant now) {
        if (accessCache.size() >= MAX_ACCESS_ENTRIES) {
            accessCache.values().removeIf(entry -> entry.at().isBefore(now.minus(ACCESS_FRESH_FOR)));
            if (accessCache.size() >= MAX_ACCESS_ENTRIES) {
                accessCache.clear();
            }
        }
        accessCache.put(key, new AccessDecision(allowed, now));
    }

    /** La reponse de la route interne : une decision, et aucune raison. */
    private record ContentAccess(boolean allowed) {}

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
