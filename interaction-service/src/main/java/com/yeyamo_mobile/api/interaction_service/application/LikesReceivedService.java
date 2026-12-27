package com.yeyamo_mobile.api.interaction_service.application;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.interaction_service.application.port.LikesReceivedCachePort;
import com.yeyamo_mobile.api.interaction_service.domain.model.RelationType;
import com.yeyamo_mobile.api.interaction_service.domain.port.RelationRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.client.AuthorPostsClient;

/**
 * Le total des « j'aime » RECUS par un compte (P4).
 *
 * <p><strong>Ce que remplace cette statistique.</strong> Le profil affichait
 * « Abonnements · Abonnés · Publications ». « Publications » valait d'ailleurs
 * toujours la taille de la page deja chargee -- {@code publications_count} est
 * pose a zero dans {@code profile.api.ts} et recalcule a l'ecran. Un nombre de
 * publications ne dit rien de ce que le compte apporte ; les j'aime recus, si.</p>
 *
 * <p><strong>Ou vit la verite.</strong> Les j'aime vivent ici
 * ({@code interaction_relations}, type {@code LIKE}, migration V1) ; l'auteur
 * d'une publication vit chez content-service. Le total est donc la jointure des
 * deux : les identifiants des publications publiees du compte, puis UNE requete
 * agregee ({@code countByTypeAndPostIdIn}) -- jamais un compte par publication.</p>
 *
 * <p><strong>Le cache, et son invalidation.</strong> Le total est garde sous
 * {@code interaction:user:<id>:likes-received}, avec le meme delai que les
 * compteurs de publication. A chaque j'aime pose ou retire,
 * {@code InteractionCommandService} demande le proprietaire de la publication et
 * efface SON total : l'invalidation est donc immediate et ciblee. Si
 * content-service ne repond pas a ce moment-la, le delai d'expiration prend le
 * relais -- un j'aime ne doit pas echouer parce qu'un voisin est lent.</p>
 *
 * <p>Le journal ne porte qu'un identifiant de compte et un nombre.</p>
 */
@Service
public class LikesReceivedService {

    private static final Logger log = LoggerFactory.getLogger(LikesReceivedService.class);

    private final RelationRepository relations;
    private final AuthorPostsClient posts;
    private final LikesReceivedCachePort cache;

    public LikesReceivedService(RelationRepository relations, AuthorPostsClient posts, LikesReceivedCachePort cache) {
        this.relations = relations;
        this.posts = posts;
        this.cache = cache;
    }

    /**
     * Le total des j'aime recus par ce compte.
     *
     * @param authorId l'identifiant d'authentification du compte dont on compte les j'aime
     */
    @Transactional(readOnly = true)
    public long likesReceivedBy(String authorId) {
        if (authorId == null || authorId.isBlank()) {
            return 0L;
        }
        String key = authorId.trim();
        return cache.get(key).orElseGet(() -> {
            List<UUID> postIds = posts.publishedPostIdsOf(key);
            if (postIds.isEmpty()) {
                /*
                 * Zero par absence de publication, ou zero parce que
                 * content-service n'a pas repondu : on ne met PAS en cache, pour
                 * que la prochaine lecture retente. Un zero fige serait pire
                 * qu'un zero provisoire.
                 */
                return 0L;
            }
            long total = relations.countOnPosts(postIds, RelationType.LIKE);
            cache.put(key, total);
            return total;
        });
    }

    /**
     * Efface le total d'un compte, apres un j'aime pose ou retire.
     *
     * <p>Appelee avec l'identifiant du PROPRIETAIRE de la publication, et non
     * celui de la personne qui aime : c'est son total a lui qui change.</p>
     */
    public void invalidate(String authorId) {
        if (authorId == null || authorId.isBlank()) {
            return;
        }
        cache.evict(authorId.trim());
        log.debug("event=INTERACTION_LIKES_RECEIVED_EVICTED");
    }
}
