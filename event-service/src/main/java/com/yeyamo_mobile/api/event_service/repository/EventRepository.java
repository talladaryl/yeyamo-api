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

    List<Event> findByPlaceIdAndStatusOrderByStartAtAsc(UUID placeId, EventStatus status);

    List<Event> findByPlaceIdAndStatusAndVisibilityOrderByStartAtAsc(UUID placeId, EventStatus status, EventVisibility visibility);

    List<Event> findByPlaceIdOrderByStartAtAsc(UUID placeId);

    Page<Event> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId, Pageable pageable);

    /** Les evenements d'un partenaire, du plus proche au plus ancien. */
    List<Event> findByPartnerIdOrderByStartAtDesc(UUID partnerId);

    List<Event> findByStatusAndStartAtAfterOrderByStartAtAsc(EventStatus status, Instant after);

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
    @org.springframework.data.jpa.repository.Query("select e from Event e "
            + "where e.status = :status and e.visibility = :visibility and e.startAt > :after "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where (p.partnerId = e.partnerId or p.ownerUserId = e.ownerUserId) and p.status <> 'APPROVED') "
            + "order by e.startAt asc")
    List<Event> findVisibleUpcoming(
            @org.springframework.data.repository.query.Param("status") EventStatus status,
            @org.springframework.data.repository.query.Param("visibility") EventVisibility visibility,
            @org.springframework.data.repository.query.Param("after") Instant after);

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
