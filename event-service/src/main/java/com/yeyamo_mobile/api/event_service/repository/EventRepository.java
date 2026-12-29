package com.yeyamo_mobile.api.event_service.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.util.Optional;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.EventVisibility;
import com.yeyamo_mobile.api.event_service.models.Event;

// PartnerStatusProjection est reference par nom JPQL ; aucun import necessaire.
public interface EventRepository extends JpaRepository<Event, UUID>,org.springframework.data.jpa.repository.JpaSpecificationExecutor<Event> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Event e where e.id = :id")
    Optional<Event> findByIdForUpdate(UUID id);

    /**
     * Les evenements dont la couverture existe mais dont la NATURE est inconnue (F2.2).
     *
     * <p>C'est l'etat des evenements crees avant F2.2. Le rattrapage les reprend,
     * et la liste se vide a mesure qu'il aboutit -- donc il s'arrete tout seul.</p>
     *
     * <p>Borne par un {@code Pageable} : un rattrapage ne doit jamais charger
     * toute la table d'un coup au demarrage.</p>
     */
    @org.springframework.data.jpa.repository.Query(
            "select e from Event e where e.coverMediaId is not null and e.coverMediaType is null")
    List<Event> findWithUnknownCoverType(org.springframework.data.domain.Pageable page);

    /** Combien il en reste, sans les charger (F2.2). */
    @org.springframework.data.jpa.repository.Query(
            "select count(e) from Event e where e.coverMediaId is not null and e.coverMediaType is null")
    long countWithUnknownCoverType();

    List<Event> findByPlaceIdAndStatusOrderByStartAtAsc(UUID placeId, EventStatus status);

    List<Event> findByPlaceIdAndStatusAndVisibilityOrderByStartAtAsc(UUID placeId, EventStatus status, EventVisibility visibility);

    List<Event> findByPlaceIdOrderByStartAtAsc(UUID placeId);

    Page<Event> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId, Pageable pageable);

    /** Les evenements d'un partenaire, du plus proche au plus ancien. */
    List<Event> findByPartnerIdOrderByStartAtDesc(UUID partnerId);

    List<Event> findByStatusAndStartAtAfterOrderByStartAtAsc(EventStatus status, Instant after);

    /** Tous les evenements d'un statut, pour le rattrapage de publication (T2-C 7.3). */
    List<Event> findByStatus(EventStatus status);

    /**
     * Les sorties a venir creees par cette personne, hors annulees.
     *
     * <p>Lues pour etre annulees a l'effacement du compte, par le chemin
     * d'annulation existant qui previent les participants.</p>
     */
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.ownerUserId = :ownerUserId "
            + "and e.startAt > :now and e.status <> com.yeyamo_mobile.api.event_service.enums.EventStatus.CANCELLED")
    List<Event> findUpcomingByOwner(
            @org.springframework.data.repository.query.Param("ownerUserId") String ownerUserId,
            @org.springframework.data.repository.query.Param("now") Instant now);

    List<Event> findByStatusAndVisibilityAndStartAtAfterOrderByStartAtAsc(EventStatus status, EventVisibility visibility, Instant after);

    /**
     * Les sorties a venir visibles du public : celles d'un partenaire dont le statut
     * n'est pas {@code APPROVED} sont exclues dans la requete, pas apres coup.
     *
     * <p>Le rattachement passe par {@code partnerId} quand un administrateur a cree la
     * sortie, et par {@code ownerUserId} quand c'est le partenaire lui-meme : une
     * sortie creee depuis le mobile ne porte pas de {@code partnerId}.</p>
     */
    /*
     * T2-B 4.1. LE critere de visibilite d'un evenement, ecrit une seule fois.
     *
     * <p>Trois changements, et chacun corrige un defaut mesure :</p>
     *
     * <p><strong>1. {@code e.endAt >= :now} remplace {@code e.startAt > :after}.</strong>
     * Un evenement COMMENCE mais pas termine disparaissait : un festival de trois
     * jours cessait d'etre « a venir » des sa premiere heure. Ce qui compte pour
     * quelqu'un qui cherche, c'est qu'il ne soit pas FINI.</p>
     *
     * <p><strong>2. Le pays du compte.</strong> La requete n'en tenait aucun
     * compte : un explorateur camerounais voyait les evenements de tous les pays.
     * Un evenement SANS pays reste visible partout -- c'est delibere, et c'est le
     * seul choix qui ne fait disparaitre aucun evenement existant ; les
     * evenements concernes sont listes par la requete d2 de
     * {@code deploy/diagnostics/T2B.md}, a completer depuis la console.</p>
     *
     * <p><strong>3. Le tri suit {@code startAt}</strong>, inchange : ce qui
     * commence le plus tot vient en premier, y compris ce qui a deja commence.</p>
     *
     * <p>Le fuseau n'entre pas dans la requete : {@code endAt} est un
     * {@code Instant}, donc un point absolu dans le temps. {@code Africa/Douala}
     * ne sert qu'a l'AFFICHAGE, cote mobile
     * ({@code features/partner-shared/douala-time}).</p>
     */
    @org.springframework.data.jpa.repository.Query("select e from Event e "
            + "where e.status = :status and e.visibility = :visibility and e.endAt >= :now "
            + "and (:countryCode is null or e.geography.countryCode is null "
            + "     or upper(e.geography.countryCode) = upper(:countryCode)) "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where (p.partnerId = e.partnerId or p.ownerUserId = e.ownerUserId) and p.status <> 'APPROVED') "
            + "order by e.startAt asc")
    List<Event> findVisibleUpcoming(
            @org.springframework.data.repository.query.Param("status") EventStatus status,
            @org.springframework.data.repository.query.Param("visibility") EventVisibility visibility,
            @org.springframework.data.repository.query.Param("now") Instant now,
            @org.springframework.data.repository.query.Param("countryCode") String countryCode);

    /** Les sorties publiees d'un lieu, hors partenaires non approuves. */
    @org.springframework.data.jpa.repository.Query("select e from Event e "
            + "where e.placeId = :placeId and e.status = :status and e.visibility = :visibility "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where (p.partnerId = e.partnerId or p.ownerUserId = e.ownerUserId) and p.status <> 'APPROVED') "
            + "order by e.startAt asc")
    List<Event> findVisibleByPlace(
            @org.springframework.data.repository.query.Param("placeId") UUID placeId,
            @org.springframework.data.repository.query.Param("status") EventStatus status,
            @org.springframework.data.repository.query.Param("visibility") EventVisibility visibility);

    /** Vrai si cette sortie appartient a un partenaire dont le statut n'est pas {@code APPROVED}. */
    @org.springframework.data.jpa.repository.Query("select count(p) > 0 from Event e, PartnerStatusProjection p "
            + "where e.id = :id and (p.partnerId = e.partnerId or p.ownerUserId = e.ownerUserId) "
            + "and p.status <> 'APPROVED'")
    boolean isHiddenByPartnerStatus(@org.springframework.data.repository.query.Param("id") UUID id);
}
