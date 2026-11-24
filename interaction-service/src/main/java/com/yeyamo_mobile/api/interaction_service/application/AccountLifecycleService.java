package com.yeyamo_mobile.api.interaction_service.application;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.interaction_service.application.port.InteractionCachePort;
import com.yeyamo_mobile.api.interaction_service.application.port.InteractionOutboxPort;
import com.yeyamo_mobile.api.interaction_service.domain.model.AuthorLifecycleState;
import com.yeyamo_mobile.api.interaction_service.domain.model.RelationType;
import com.yeyamo_mobile.api.interaction_service.domain.port.AuthorLifecycleRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.RelationEntity;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringCheckInRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringCommentRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringRelationRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringShareRepository;

/**
 * Les trois transitions de la suppression de compte, vues d'interaction-service.
 *
 * <p>Ce service distingue deux familles de donnees, comme le §5 des regles
 * fonctionnelles le demande :</p>
 * <ul>
 *   <li><strong>supprimees</strong> : les « j'aime », les favoris, les partages,
 *       les « j'aime » sur commentaires, les passages et les recus de commande.
 *       Ce sont des gestes, pas du contenu : personne ne les lira plus.</li>
 *   <li><strong>conservees et anonymisees</strong> : les commentaires et les
 *       avis. Le texte reste, et c'est user-service qui rend
 *       {@code accountState = DELETED}, d'ou le libelle « Compte supprime »
 *       affiche par le mobile. Rien n'est reecrit ici.</li>
 * </ul>
 *
 * <p><strong>Les compteurs.</strong> Ceux de ce service sont calcules a la
 * demande ({@code countByPostIdAndType}) : supprimer les lignes suffit, il n'y
 * a rien a recalculer. En revanche feed-service garde une <em>copie</em> des
 * compteurs dans {@code feed_metrics} : chaque « j'aime » supprime emet donc
 * {@code interaction.like.removed}, l'evenement que feed-service consomme deja
 * pour decrementer. Et le cache de chaque publication touchee est vide.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final AuthorLifecycleRepository lifecycles;
    private final SpringRelationRepository relations;
    private final SpringShareRepository shares;
    private final SpringCheckInRepository checkIns;
    private final SpringCommentRepository comments;
    private final InteractionOutboxPort outbox;
    private final InteractionCachePort cache;

    public AccountLifecycleService(AuthorLifecycleRepository lifecycles, SpringRelationRepository relations,
            SpringShareRepository shares, SpringCheckInRepository checkIns, SpringCommentRepository comments,
            InteractionOutboxPort outbox, InteractionCachePort cache) {
        this.lifecycles = Objects.requireNonNull(lifecycles, "AuthorLifecycleRepository est requis");
        this.relations = relations;
        this.shares = shares;
        this.checkIns = checkIns;
        this.comments = comments;
        this.outbox = outbox;
        this.cache = cache;
    }

    /**
     * Suppression demandee : les commentaires et les avis de cette personne
     * deviennent invisibles, ceux d'aujourd'hui comme ceux de demain.
     *
     * <p>Rien n'est detruit. Par auteur et non par commentaire, parce qu'un
     * jeton d'acces reste valide jusqu'a trente minutes apres la
     * desactivation.</p>
     *
     * @return vrai si l'etat a bien ete ecrit
     */
    @Transactional
    public boolean mask(String authUserId, Instant occurredAt) {
        boolean applied = apply(authUserId, occurredAt, true, false);
        if (applied) evictTouchedPosts(authUserId);
        return applied;
    }

    /** Suppression annulee : tout redevient visible tel quel. */
    @Transactional
    public boolean unmask(String authUserId, Instant occurredAt) {
        boolean applied = apply(authUserId, occurredAt, false, false);
        if (applied) evictTouchedPosts(authUserId);
        return applied;
    }

    /**
     * Effacement : les gestes partent, le contenu reste et redevient visible.
     *
     * <p>{@code masked} repasse a faux : les commentaires et les avis sont
     * conserves et doivent reapparaitre, signes « Compte supprime ». Pendant le
     * delai de grace ils etaient caches, parce que la personne pouvait encore
     * revenir ; une fois le compte efface, ce qui appartient a la conversation
     * des autres revient.</p>
     *
     * @return le nombre de « j'aime » et favoris supprimes
     */
    @Transactional
    public int erase(String authUserId, String correlationId, Instant occurredAt) {
        if (!apply(authUserId, occurredAt, false, true)) return 0;

        Set<UUID> touched = new LinkedHashSet<>(comments.findPostIdsCommentedBy(authUserId));
        touched.addAll(shares.findPostIdsSharedBy(authUserId));

        List<RelationEntity> owned = relations.findByUserId(authUserId);
        for (RelationEntity relation : owned) {
            UUID postId = relation.getPostId();
            touched.add(postId);
            relations.delete(relation);
            // Le meme evenement que le retrait manuel : feed-service sait deja
            // decrementer sa copie du compteur.
            outbox.append(removalEvent(relation.getType()), "post", postId.toString(), authUserId, correlationId,
                    Map.of("postId", postId, "userId", authUserId));
        }

        int commentLikes = comments.deleteCommentLikesOf(authUserId);
        int removedShares = shares.deleteByUserId(authUserId);
        checkIns.findByUserIdOrderByOccurredAtDesc(authUserId,
                org.springframework.data.domain.PageRequest.of(0, 1000)).forEach(checkIns::delete);

        touched.forEach(cache::evict);

        log.info("event=INTERACTION_ACCOUNT_ERASED authUserId={} relations={} commentLikes={} shares={} posts={}",
                authUserId, owned.size(), commentLikes, removedShares, touched.size());
        return owned.size();
    }

    /**
     * Ecrit l'etat de cycle de vie, si cet evenement n'est pas perime.
     *
     * <p>Ceinture par-dessus la bretelle de la cle de partition : un evenement
     * anterieur au dernier applique est ignore, et un auteur efface est
     * absorbant.</p>
     */
    private boolean apply(String authUserId, Instant occurredAt, boolean masked, boolean erased) {
        if (authUserId == null || authUserId.isBlank()) return false;
        AuthorLifecycleState current = lifecycles.state(authUserId);
        if (!current.accepts(occurredAt)) return false;
        Instant cursor = occurredAt != null ? occurredAt : current.lastEventAt();
        lifecycles.save(authUserId, masked, erased || current.erased(), cursor);
        return true;
    }

    /**
     * Vide le cache des publications ou cette personne a laisse quelque chose.
     *
     * <p>Les compteurs mis en cache incluent ses commentaires : sans cela, le
     * nombre affiche resterait celui d'avant le masquage.</p>
     */
    private void evictTouchedPosts(String authUserId) {
        Set<UUID> touched = new LinkedHashSet<>(comments.findPostIdsCommentedBy(authUserId));
        touched.forEach(cache::evict);
    }

    private String removalEvent(RelationType type) {
        return "interaction." + type.name().toLowerCase(java.util.Locale.ROOT) + ".removed";
    }
}
