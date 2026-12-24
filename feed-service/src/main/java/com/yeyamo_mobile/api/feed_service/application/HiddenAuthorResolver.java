package com.yeyamo_mobile.api.feed_service.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;
import com.yeyamo_mobile.api.feed_service.application.port.HiddenAuthorCachePort;
import com.yeyamo_mobile.api.feed_service.infrastructure.client.HiddenAuthorClient;

/**
 * Les comptes masques pour un spectateur, avec repli (H1.2).
 *
 * <p><strong>L'incident.</strong> Le fil demandait cette liste a user-service a
 * chaque page et rendait 503 des que l'appel echouait. Quand les routes internes
 * de user-service se sont mises a refuser, le fil est devenu indisponible
 * pendant plus de trente heures : une seule lecture distante arretait tout
 * l'ecran d'accueil. Une lecture qui ne sert qu'a RETIRER des publications ne
 * doit jamais pouvoir vider le fil.</p>
 *
 * <p><strong>Les trois echelons, dans cet ordre.</strong></p>
 * <ol>
 *   <li>La reponse de user-service, mise en cache cinq minutes par spectateur.
 *       Le cache evite aussi un appel par page pendant un defilement.</li>
 *   <li>En cas de panne, la DERNIERE reponse connue pour ce spectateur, meme
 *       perimee. Elle vaut mieux que rien : une liste de blocages change
 *       rarement.</li>
 *   <li>Sinon, les blocages connus localement
 *       ({@code feed_blocked_authors}, alimentee par {@code social.blocked}).</li>
 * </ol>
 *
 * <p><strong>Ce que le fil ferme de toute facon.</strong> Les comptes en
 * sourdine ({@code FeedQueryService:152}) et les comptes desactives ou effaces
 * ({@code feed_deactivated_authors}) sont filtres localement, sans aucun appel
 * distant. La degradation ne les concerne donc pas.</p>
 *
 * <p><strong>Les ecritures ne degradent pas.</strong> Ce repli vaut pour la
 * LECTURE du fil. Toute ecriture qui depend d'une regle de blocage garde son
 * refus ferme : on peut accepter d'afficher un fil incomplet, jamais d'ecrire
 * sans connaitre la regle.</p>
 *
 * <p><strong>Ce que le cache coute.</strong> Un blocage pose a l'instant
 * s'applique immediatement sur l'instance qui consomme {@code social.blocked},
 * parce qu'elle oublie alors le spectateur concerne. Avec PLUSIEURS instances,
 * seule celle qui a consomme l'evenement oublie : une autre peut servir sa
 * liste d'il y a moins de cinq minutes. Le compte bloque reste par ailleurs
 * ferme partout ailleurs -- abonnement refuse, identite masquee, profil ferme --
 * et {@code FeedProjectionCommandService.block} invalide en plus le cache de
 * pages. C'est le prix, assume, de ne plus jamais rendre le fil indisponible.</p>
 */
@Component
public class HiddenAuthorResolver implements HiddenAuthorCachePort {
    /** Duree de fraicheur demandee pour la liste d'un spectateur. */
    static final Duration FRESH_FOR = Duration.ofMinutes(5);

    /**
     * Plafond du cache.
     *
     * <p>Une entree par spectateur actif ; au-dela, les entrees perimees partent
     * d'abord, et si cela ne suffit pas le cache est vide entierement. Mieux
     * vaut rappeler user-service que faire grossir la memoire sans borne.</p>
     */
    static final int MAX_ENTRIES = 20_000;

    private static final Logger log = LoggerFactory.getLogger(HiddenAuthorResolver.class);

    private final HiddenAuthorClient client;
    private final FeedProjectionPort projections;
    private final java.util.function.Supplier<Instant> clock;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    // Deux constructeurs : Spring doit savoir lequel prendre, sans quoi il
    // cherche un constructeur sans argument et le contexte ne demarre plus.
    @org.springframework.beans.factory.annotation.Autowired
    public HiddenAuthorResolver(HiddenAuthorClient client, FeedProjectionPort projections) {
        this(client, projections, Instant::now);
    }

    /**
     * Avec une horloge donnee : la fraicheur de cinq minutes et le repli sur une
     * reponse perimee ne sont verifiables qu'en faisant avancer le temps.
     */
    HiddenAuthorResolver(HiddenAuthorClient client, FeedProjectionPort projections,
            java.util.function.Supplier<Instant> clock) {
        this.client = client;
        this.projections = projections;
        this.clock = clock;
    }

    /** Une reponse connue, et l'instant ou elle a ete obtenue. */
    private record Entry(Set<String> hidden, Instant at) { }

    /** Les comptes a retirer du fil de ce spectateur. Ne leve jamais. */
    public Set<String> hiddenFor(String viewerAuthUserId) {
        if (viewerAuthUserId == null || viewerAuthUserId.isBlank()) {
            return Set.of();
        }
        Instant now = clock.get();
        Entry known = cache.get(viewerAuthUserId);
        if (known != null && known.at().isAfter(now.minus(FRESH_FOR))) {
            return known.hidden();
        }
        try {
            Set<String> live = client.hiddenFor(viewerAuthUserId);
            remember(viewerAuthUserId, live, now);
            return live;
        } catch (RuntimeException unavailable) {
            return degraded(viewerAuthUserId, known, now, unavailable);
        }
    }

    /**
     * Oublie la liste d'un spectateur.
     *
     * <p>Appelee quand un blocage le concernant est projete : sa liste vient de
     * changer, et la servir encore montrerait les publications d'un compte qu'il
     * vient de bloquer.</p>
     */
    @Override
    public void forget(String authUserId) {
        if (authUserId != null && !authUserId.isBlank()) {
            cache.remove(authUserId);
        }
    }

    private Set<String> degraded(String viewer, Entry known, Instant now, RuntimeException cause) {
        if (known != null) {
            // Aucun identifiant de compte : une liste de blocages est personnelle.
            log.warn("event=FEED_HIDDEN_AUTHORS_DEGRADED level=cache ageSeconds={} count={} errorType={}",
                    Duration.between(known.at(), now).toSeconds(), known.hidden().size(),
                    cause.getClass().getSimpleName());
            return known.hidden();
        }
        Set<String> local = projections.locallyBlockedAuthors(viewer);
        log.warn("event=FEED_HIDDEN_AUTHORS_DEGRADED level=local count={} errorType={}",
                local.size(), cause.getClass().getSimpleName());
        return local;
    }

    private void remember(String viewer, Set<String> hidden, Instant now) {
        if (cache.size() >= MAX_ENTRIES) {
            cache.values().removeIf(entry -> entry.at().isBefore(now.minus(FRESH_FOR)));
            if (cache.size() >= MAX_ENTRIES) {
                cache.clear();
            }
        }
        cache.put(viewer, new Entry(Set.copyOf(hidden), now));
    }
}
