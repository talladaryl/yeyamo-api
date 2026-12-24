package com.yeyamo_mobile.api.user_service.infrastructure.persistence;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.PageRequest;

import com.yeyamo_mobile.api.user_service.domain.model.ProfileStatus;

public interface SpringDataUserProfileRepository extends JpaRepository<UserProfileEntity, UUID> {
    Optional<UserProfileEntity> findByAuthUserId(String authUserId);

    /** Le profil que porte cet identifiant public, sans tenir compte de la casse (T2-D 1.2). */
    @org.springframework.data.jpa.repository.Query(
            "select p from UserProfileEntity p where lower(p.publicHandle) = lower(:handle)")
    Optional<UserProfileEntity> findByPublicHandle(
            @org.springframework.data.repository.query.Param("handle") String handle);

    /** Les profils sans identifiant public : exactement ce que le rattrapage parcourt. */
    @org.springframework.data.jpa.repository.Query("select p from UserProfileEntity p where p.publicHandle is null")
    List<UserProfileEntity> findWithoutPublicHandle();
    boolean existsByAuthUserId(String authUserId);
    List<UserProfileEntity> findByAuthUserIdIn(List<String> authUserIds);

    /**
     * La recherche de comptes (T2-A 1.3).
     *
     * <p>Le filtre {@code p.visibility = :visibility} a ete RETIRE. Il excluait
     * des resultats tout compte non public, donc un compte actif et
     * parfaitement joignable devenait introuvable par son nom -- alors que son
     * nom s'affiche deja sous chacune de ses publications. Un compte
     * {@code FOLLOWERS_ONLY} est desormais trouve, nomme, et son contenu reste
     * ferme : c'est l'ecran de profil qui le dit, et {@code contentVisible} qui
     * le porte.</p>
     *
     * <p>Le filtre de statut reste : un compte efface ou masque pendant le delai
     * de suppression ne se cherche pas. Les comptes bloques sont retires par
     * {@code BlockPolicy}, apres coup, parce que le blocage depend du
     * spectateur.</p>
     */
    @Query("""
            select p from UserProfileEntity p
            where p.status = :status
              and (:query = '' or lower(p.displayName) like lower(concat('%', :query, '%')))
            """)
    Page<UserProfileEntity> searchActive(@Param("query") String query,
            @Param("status") ProfileStatus status,
            Pageable pageable);

    @Query("select p.authUserId from UserProfileEntity p where p.status = 'ACTIVE' and (p.lastActiveAt is null or p.lastActiveAt < :before) order by p.lastActiveAt asc nulls first")
    List<String> findInactiveAuthUserIds(@Param("before") java.time.Instant before, Pageable pageable);

    /**
     * Note l'activite d'un compte, et RIEN d'autre (T2-A 7.2).
     *
     * <p><strong>Le defaut corrige.</strong> {@code POST /users/me/activity}
     * chargeait l'entite entiere et la reecrivait : Hibernate emettait
     * {@code update user_profiles set <TOUTES les colonnes> ... where id = ? and
     * version = ?}. Deux appels a quelques millisecondes d'intervalle -- le
     * mobile en envoyait deux -- et le second perdait la course :
     * {@code ObjectOptimisticLockingFailureException: Unexpected row count
     * (expected row count 1 but was 0)}, rendu en 500. Pire que le 500 : un
     * champ modifie au meme instant par un autre ecran etait ECRASE par les
     * valeurs chargees avant lui.</p>
     *
     * <p>Une colonne, et le verrou n'est pas lu. {@code last_active_at} n'est pas
     * une donnee que deux ecrans se disputent : la derniere ecriture gagne, et
     * c'est exactement le resultat voulu. La version n'est pas incrementee, donc
     * une vraie modification de profil en cours n'est pas invalidee par un simple
     * passage au premier plan.</p>
     *
     * <p>Le filtre sur {@code lastActiveAt} porte la limitation de frequence EN
     * BASE : deux appels simultanes ne font plus qu'une ecriture, et le second
     * rend {@code 0} sans erreur.</p>
     *
     * @return 1 si l'activite a ete notee, 0 si elle l'avait deja ete assez
     *   recemment ou si le profil n'existe pas.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update UserProfileEntity p
               set p.lastActiveAt = :now
             where p.authUserId = :authUserId
               and (p.lastActiveAt is null or p.lastActiveAt < :notBefore)
            """)
    int touchActivity(@Param("authUserId") String authUserId,
            @Param("now") java.time.Instant now,
            @Param("notBefore") java.time.Instant notBefore);

    /** La meme chose pour une connexion : les deux dates, et rien d'autre. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update UserProfileEntity p
               set p.lastActiveAt = :now, p.lastLoginAt = :now
             where p.authUserId = :authUserId
            """)
    int touchLogin(@Param("authUserId") String authUserId, @Param("now") java.time.Instant now);
}
