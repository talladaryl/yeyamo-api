package com.yeyamo_mobile.api.messaging_service.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.messaging_service.domain.AuthorLifecycleState;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.ConversationMemberRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.DeactivatedAuthorEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.DeactivatedAuthorRepository;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.MessageIdempotencyRepository;

/**
 * Les trois transitions de la suppression de compte, vues de la messagerie.
 *
 * <p>Deux familles de donnees, comme le §5 des regles fonctionnelles le
 * demande :</p>
 * <ul>
 *   <li><strong>conservees et anonymisees</strong> : les messages. Le texte
 *       reste, et c'est user-service qui rend {@code accountState = DELETED},
 *       d'ou le libelle « Compte supprime » affiche par le mobile. Rien n'est
 *       reecrit ici.</li>
 *   <li><strong>supprimees</strong> : l'appartenance aux conversations, et les
 *       cles d'idempotence d'envoi.</li>
 * </ul>
 *
 * <p><strong>Ce qui n'est pas touche, et pourquoi.</strong> Les conversations
 * elles-memes sont conservees, meme celles dont cette personne est
 * {@code owner} : les supprimer detruirait les messages de tous les autres
 * participants. Et {@code outing_group_links} est conserve : c'est la source de
 * verite entre une sortie et son groupe, avec {@code owner_user_id} non nul --
 * le supprimer orphelinerait le groupe pour tous les participants. L'annulation
 * des sorties a venir appartient a event-service.</p>
 *
 * <p>{@code memberCount} est calcule a la demande
 * ({@code countByConversationIdAndStatus}) : il suit tout seul, au masquage
 * comme a la suppression des lignes.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final DeactivatedAuthorRepository lifecycles;
    private final ConversationMemberRepository members;
    private final MessageIdempotencyRepository idempotency;

    public AccountLifecycleService(DeactivatedAuthorRepository lifecycles, ConversationMemberRepository members,
            MessageIdempotencyRepository idempotency) {
        this.lifecycles = Objects.requireNonNull(lifecycles, "DeactivatedAuthorRepository est requis");
        this.members = members;
        this.idempotency = idempotency;
    }

    /**
     * Suppression demandee : les messages de cette personne et son appartenance
     * aux conversations deviennent invisibles.
     *
     * <p>Rien n'est detruit. Par personne et non par message, parce qu'un jeton
     * d'acces reste valide jusqu'a trente minutes apres la desactivation.</p>
     *
     * @return vrai si l'etat a bien ete ecrit
     */
    @Transactional
    public boolean mask(String authUserId, Instant occurredAt) {
        return apply(authUserId, occurredAt, true, false);
    }

    /** Suppression annulee : tout redevient visible tel quel. */
    @Transactional
    public boolean unmask(String authUserId, Instant occurredAt) {
        return apply(authUserId, occurredAt, false, false);
    }

    /**
     * Effacement : l'appartenance part, les messages restent et redeviennent
     * visibles, signes « Compte supprime ».
     *
     * <p>{@code masked} repasse a faux pour cette raison : pendant le delai de
     * grace les messages etaient caches, parce que la personne pouvait encore
     * revenir ; une fois le compte efface, ce qui appartient a la conversation
     * des autres revient.</p>
     *
     * @return le nombre d'appartenances supprimees
     */
    @Transactional
    public int erase(String authUserId, Instant occurredAt) {
        if (!apply(authUserId, occurredAt, false, true)) return 0;

        int removedMemberships = members.deleteByUserId(authUserId);
        int removedKeys = idempotency.deleteBySenderId(authUserId);

        log.info("event=MESSAGING_ACCOUNT_ERASED authUserId={} memberships={} idempotencyKeys={}",
                authUserId, removedMemberships, removedKeys);
        return removedMemberships;
    }

    /** Les conversations de cette personne, pour les journaux et les tests. */
    @Transactional(readOnly = true)
    public List<java.util.UUID> conversationsOf(String authUserId) {
        return members.findByUserId(authUserId).stream()
                .map(com.yeyamo_mobile.api.messaging_service.infrastructure.persistence
                        .ConversationMemberEntity::getConversationId)
                .distinct()
                .toList();
    }

    /**
     * Ecrit l'etat de cycle de vie, si cet evenement n'est pas perime.
     *
     * <p>Ceinture par-dessus la bretelle de la cle de partition : un evenement
     * anterieur au dernier applique est ignore, et un compte efface est
     * absorbant.</p>
     */
    private boolean apply(String authUserId, Instant occurredAt, boolean masked, boolean erased) {
        if (authUserId == null || authUserId.isBlank()) return false;
        AuthorLifecycleState current = lifecycles.findById(authUserId)
                .map(row -> new AuthorLifecycleState(row.isMasked(), row.isErased(), row.getLastEventAt()))
                .orElse(AuthorLifecycleState.UNKNOWN);
        if (!current.accepts(occurredAt)) return false;

        Instant cursor = occurredAt != null ? occurredAt : current.lastEventAt();
        DeactivatedAuthorEntity row = lifecycles.findById(authUserId)
                .orElseGet(() -> new DeactivatedAuthorEntity(authUserId, masked, erased, cursor));
        row.setMasked(masked);
        row.setErased(erased || current.erased());
        row.setLastEventAt(cursor);
        lifecycles.save(row);
        return true;
    }
}
