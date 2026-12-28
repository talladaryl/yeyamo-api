package com.yeyamo_mobile.api.notification_service.infrastructure.persistence;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReengagementStateRepository extends JpaRepository<ReengagementStateEntity, String> {

    /** L'etat des relances de cette personne. */
    @Modifying
    @Query("delete from ReengagementStateEntity s where s.userId = :userId")
    int deleteByUserId(@Param("userId") String userId);

    /**
     * Prend le droit d'envoyer, pour une personne qui en a deja recu un (AP 3.2).
     *
     * <p><strong>Pourquoi ce n'est pas un {@code save}.</strong> La version
     * precedente lisait l'etat, comparait la date, puis ecrivait. Avec DEUX
     * instances -- et il y en a deux en production -- les deux lisaient la meme
     * vieille date, les deux concluaient \u00ab on peut envoyer \u00bb, et la personne
     * recevait le resume en double. Ici, la condition est DANS l'ecriture :
     * PostgreSQL verrouille la ligne, la seconde instance attend, puis reevalue
     * {@code lastSentAt < :notAfter} sur la valeur deja ecrite par la premiere et
     * ne touche rien. Celle qui obtient 1 envoie ; celle qui obtient 0 se tait.</p>
     *
     * @param notAfter la date avant laquelle le dernier envoi doit se situer,
     *                 c'est-a-dire {@code maintenant - delai de repos}
     * @return 1 si le droit est pris, 0 si une autre instance l'a deja
     */
    @Modifying
    @Query("update ReengagementStateEntity s set s.lastSentAt = :now"
            + " where s.userId = :userId and s.lastSentAt < :notAfter")
    int claim(@Param("userId") String userId, @Param("now") Instant now,
            @Param("notAfter") Instant notAfter);

    /**
     * Prend le droit d'envoyer le TOUT PREMIER resume (AP 3.2).
     *
     * <p>Il n'y a pas encore de ligne a verrouiller : c'est l'insertion qui sert
     * de verrou, et {@code ON CONFLICT DO NOTHING} fait que la seconde instance
     * obtient 0. Requete native, parce que JPQL ne sait pas ecrire
     * {@code ON CONFLICT}.</p>
     *
     * @return 1 si la ligne vient d'etre creee, 0 si elle existait deja
     */
    @Modifying
    @Query(value = "insert into reengagement_digest_state(user_id, last_sent_at)"
            + " values (:userId, :now) on conflict (user_id) do nothing", nativeQuery = true)
    int claimFirst(@Param("userId") String userId, @Param("now") Instant now);
}
