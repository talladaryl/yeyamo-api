package com.yeyamo_mobile.api.booking_service.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateOffer;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferDetailView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferSlotView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferSummaryView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.ProposedPlace;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.PublicOfferView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.UpdateOffer;
import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;
import com.yeyamo_mobile.api.booking_service.domain.ProposedPlaceStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.OfferMediaClient;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.PlaceSummaryClient;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferMediaEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferMediaRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusProjection;

/**
 * Les offres réservables d'un partenaire.
 *
 * <p>Une offre porte le type, le titre, les images, le lieu, le tarif et les règles ;
 * ses créneaux ne portent que l'horaire et la capacité. Le partenaire et le
 * propriétaire sont posés <strong>par le serveur</strong>, depuis la projection de
 * statut : le corps d'une requête ne les porte pas, et ne pourrait donc pas les
 * usurper.</p>
 */
@Service
public class OfferService {

    /** Durée de la fenêtre de lecture publique des créneaux. */
    private static final int PUBLIC_SLOT_WINDOW_DAYS = 30;

    private final BookableOfferRepository offers;
    private final BookableOfferMediaRepository media;
    private final ActivitySlotRepository slots;
    private final BookingRepository bookings;
    private final PartnerStatusGuard partnerStatus;
    private final BookingOutboxPort outbox;
    private final OfferMediaClient mediaOwnership;
    private final PlaceSummaryClient places;

    public OfferService(BookableOfferRepository offers, BookableOfferMediaRepository media,
            ActivitySlotRepository slots, BookingRepository bookings, PartnerStatusGuard partnerStatus,
            BookingOutboxPort outbox,
            @Autowired(required = false) OfferMediaClient mediaOwnership,
            @Autowired(required = false) PlaceSummaryClient places) {
        this.offers = Objects.requireNonNull(offers);
        this.media = Objects.requireNonNull(media);
        this.slots = Objects.requireNonNull(slots);
        this.bookings = Objects.requireNonNull(bookings);
        this.partnerStatus = Objects.requireNonNull(partnerStatus);
        this.outbox = Objects.requireNonNull(outbox);
        this.mediaOwnership = mediaOwnership;
        this.places = places;
    }

    // ------------------------------------------------------------- écriture

    @Transactional
    public OfferDetailView create(CreateOffer command, String actor, String correlation) {
        PartnerStatusProjection partner = approvedPartner(actor);
        requireExactlyOnePlace(command.placeId(), command.proposedPlace());
        requireOwnedImages(command.mediaIds(), actor);

        BookableOfferEntity offer = BookableOfferEntity.draft(partner.getPartnerId(), actor, command.kind(),
                command.title(), command.description(), command.unitPrice(), command.depositRate(),
                command.cancellationWindow(), command.lateToleranceMinutes(), command.maxPartySize(),
                "XAF", command.countryCode());
        applyPlace(offer, command.placeId(), command.proposedPlace());
        BookableOfferEntity saved = offers.save(offer);
        replaceGallery(saved.getId(), command.mediaIds());
        if (command.proposedPlace() != null) {
            publishPlaceProposed(saved, command.proposedPlace(), correlation, actor);
        }
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "offer.created", saved.getId().toString(),
                correlation, offerPayload(saved));
        return detail(saved);
    }

    @Transactional
    public OfferDetailView update(UUID offerId, UpdateOffer command, String actor, String correlation) {
        approvedPartner(actor);
        BookableOfferEntity offer = owned(offerId, actor);
        boolean locked = bookings.countActiveByOffer(offerId) > 0;
        if (locked) {
            refuseLockedChanges(offer, command);
        }
        requireOwnedImages(command.mediaIds(), actor);

        offer.applyTitle(command.title(), command.description());
        if (!locked) {
            if (command.unitPrice() != null || command.depositRate() != null) {
                offer.applyPricing(command.unitPrice() == null ? offer.getUnitPrice() : command.unitPrice(),
                        command.depositRate() == null ? offer.getDepositRate() : command.depositRate());
            }
            offer.applyRules(
                    command.cancellationWindow() == null ? offer.getCancellationWindow() : command.cancellationWindow(),
                    command.lateToleranceMinutes() == null ? offer.getLateToleranceMinutes()
                            : command.lateToleranceMinutes(),
                    command.maxPartySize() == null ? offer.getMaxPartySize() : command.maxPartySize());
            if (command.placeId() != null || command.proposedPlace() != null) {
                requireExactlyOnePlace(command.placeId(), command.proposedPlace());
                applyPlace(offer, command.placeId(), command.proposedPlace());
                if (command.proposedPlace() != null) {
                    publishPlaceProposed(offer, command.proposedPlace(), correlation, actor);
                }
            }
        }
        BookableOfferEntity saved = offers.save(offer);
        if (command.mediaIds() != null) {
            replaceGallery(saved.getId(), command.mediaIds());
        }
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "offer.updated", saved.getId().toString(),
                correlation, offerPayload(saved));
        return detail(saved);
    }

    /**
     * Publie l'offre.
     *
     * <p>Exige au moins une image et au moins un créneau <strong>futur et
     * ouvert</strong> : sans image, la page publique serait vide ; sans créneau, elle
     * annoncerait une offre que personne ne peut réserver.</p>
     */
    @Transactional
    public OfferDetailView publish(UUID offerId, String actor, String correlation) {
        approvedPartner(actor);
        BookableOfferEntity offer = owned(offerId, actor);
        List<String> missing = new ArrayList<>();
        if (media.countByOfferId(offerId) == 0) {
            missing.add("MEDIA");
        }
        if (slots.countFutureOpen(offerId, Instant.now()) == 0) {
            missing.add("SLOT");
        }
        if (!missing.isEmpty()) {
            throw new BookingException("OFFER_PUBLISH_REQUIREMENTS_MISSING",
                    "Il manque " + String.join(", ", missing), 422, Map.of("missing", missing));
        }
        offer.publish();
        BookableOfferEntity saved = offers.save(offer);
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "offer.published", offerId.toString(),
                correlation, offerPayload(saved));
        return detail(saved);
    }

    /** Retour en brouillon, refusé dès qu'une réservation active existe. */
    @Transactional
    public OfferDetailView unpublish(UUID offerId, String actor, String correlation) {
        approvedPartner(actor);
        BookableOfferEntity offer = owned(offerId, actor);
        if (bookings.countActiveByOffer(offerId) > 0) {
            throw new BookingException("OFFER_LOCKED_AFTER_BOOKINGS",
                    "Des reservations existent : l'offre ne repasse pas en brouillon", 409,
                    Map.of("fields", List.of("status")));
        }
        offer.unpublish();
        BookableOfferEntity saved = offers.save(offer);
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "offer.unpublished", offerId.toString(),
                correlation, offerPayload(saved));
        return detail(saved);
    }

    /** Applique la décision prise sur un lieu proposé depuis une offre. */
    @Transactional
    public void applyPlaceDecision(UUID offerId, UUID placeId, ProposedPlaceStatus decision) {
        BookableOfferEntity offer = offers.findById(offerId).orElse(null);
        if (offer == null) {
            return;
        }
        if (decision != ProposedPlaceStatus.REJECTED && placeId != null && places != null) {
            try {
                PlaceSummaryClient.PlaceSummary summary = places.requirePublished(placeId);
                offer.attachPlace(summary.id(), summary.name(), summary.address(), summary.latitude(),
                        summary.longitude());
                offer.applyPlaceDecision(placeId, decision);
                offers.save(offer);
                return;
            } catch (BookingException unavailable) {
                // Le rattachement attendra : l'offre garde son adresse et reste visible.
                offer.applyPlaceDecision(null, decision);
                offers.save(offer);
                return;
            }
        }
        offer.applyPlaceDecision(decision == ProposedPlaceStatus.REJECTED ? null : placeId, decision);
        offers.save(offer);
    }

    // -------------------------------------------------------------- lecture

    @Transactional(readOnly = true)
    public List<OfferSummaryView> mine(String actor, String scope) {
        Instant now = Instant.now();
        List<BookableOfferEntity> all = offers.findByOwnerUserIdOrderByCreatedAtDesc(actor);
        List<OfferSummaryView> views = new ArrayList<>();
        for (BookableOfferEntity offer : all) {
            Instant next = slots.findNextOpenStart(offer.getId(), now);
            boolean draft = offer.getStatus() == OfferStatus.DRAFT;
            boolean past = offer.getStatus() == OfferStatus.PUBLISHED && next == null;
            boolean matches = switch (scope == null ? "active" : scope) {
                case "draft" -> draft;
                case "past" -> past || offer.getStatus() == OfferStatus.ARCHIVED;
                default -> offer.getStatus() == OfferStatus.PUBLISHED && next != null;
            };
            if (matches) {
                views.add(summary(offer, next, now));
            }
        }
        return views;
    }

    @Transactional(readOnly = true)
    public OfferDetailView detail(UUID offerId, String actor) {
        return detail(owned(offerId, actor));
    }

    /** La liste publique : offres publiées de partenaires approuvés, avec un créneau. */
    @Transactional(readOnly = true)
    public Page<PublicOfferView> published(OfferKind kind, Pageable pageable) {
        return published(kind, null, pageable);
    }

    /**
     * Les offres publiques, eventuellement restreintes a un lieu (T2-B 3.1).
     *
     * <p>Le filtre par lieu est AJOUTE : la fiche d'un lieu n'avait aucun moyen
     * de montrer ses offres. Les conditions de visibilite ne changent pas --
     * publiee, partenaire approuve, au moins un creneau futur ouvert et non
     * complet -- donc une offre expiree ou epuisee reste invisible ici aussi.</p>
     */
    public Page<PublicOfferView> published(OfferKind kind, java.util.UUID placeId, Pageable pageable) {
        Instant now = Instant.now();
        // C7 1.3. Sans filtre de type, la requete n'envoie plus de parametre a
        // typer : c'est la meme correction que pour la liste des partenaires.
        Page<BookableOfferEntity> page = placeId != null
                ? offers.findPublishedWithOpenSlotsOfPlace(OfferStatus.PUBLISHED, placeId, now, pageable)
                : kind == null
                ? offers.findPublishedWithOpenSlots(OfferStatus.PUBLISHED, now, pageable)
                : offers.findPublishedWithOpenSlotsOfKind(OfferStatus.PUBLISHED, kind, now, pageable);
        return page.map(offer -> publicView(offer, List.of()));
    }

    @Transactional(readOnly = true)
    public PublicOfferView publicDetail(UUID offerId) {
        BookableOfferEntity offer = offers.findVisibleById(offerId, OfferStatus.PUBLISHED)
                .orElseThrow(() -> new NoSuchElementException("Offre introuvable"));
        Instant now = Instant.now();
        List<OfferSlotView> bookable = slots
                .findBookableByOffer(offerId, now, now.plus(PUBLIC_SLOT_WINDOW_DAYS, ChronoUnit.DAYS))
                .stream().map(OfferService::slotView).toList();
        return publicView(offer, bookable);
    }

    @Transactional(readOnly = true)
    public List<UUID> gallery(UUID offerId) {
        return media.findByOfferIdOrderByPositionAsc(offerId).stream()
                .map(BookableOfferMediaEntity::getMediaId).toList();
    }

    /** L'offre, vérifiée comme appartenant à cet acteur. Utilisé par le service des créneaux. */
    @Transactional(readOnly = true)
    public BookableOfferEntity requireOwned(UUID offerId, String actor) {
        return owned(offerId, actor);
    }

    // --------------------------------------------------------------- outils

    private PartnerStatusProjection approvedPartner(String actor) {
        // Le statut du partenaire est la seule barriere : un partenaire suspendu ne
        // cree ni ne modifie rien, et le refus est un 409 PARTNER_UNAVAILABLE.
        partnerStatus.requireWritable(actor);
        return partnerStatus.byOwner(actor)
                .orElseThrow(() -> new BookingException("PARTNER_NOT_FOUND", "Aucun partenaire pour ce compte"));
    }

    private BookableOfferEntity owned(UUID offerId, String actor) {
        BookableOfferEntity offer = offers.findById(offerId)
                .orElseThrow(() -> new NoSuchElementException("Offre introuvable"));
        if (!offer.getOwnerUserId().equals(actor)) {
            throw new BookingException("OFFER_FORBIDDEN", "Cette offre appartient a un autre partenaire");
        }
        return offer;
    }

    /**
     * Un lieu, et un seul : soit un lieu de YeYamo, soit un lieu signalé.
     *
     * <p>Même contrat que les événements : les deux ensemble n'ont pas de sens, et
     * aucun des deux laisserait une offre sans adresse.</p>
     */
    private void requireExactlyOnePlace(UUID placeId, ProposedPlace proposed) {
        if (placeId != null && proposed != null) {
            throw new BookingException("OFFER_PLACE_CONFLICT",
                    "Choisissez un lieu existant ou un nouveau lieu, pas les deux", 400);
        }
        if (placeId == null && proposed == null) {
            throw new BookingException("OFFER_PLACE_REQUIRED", "Choisissez un lieu pour votre offre", 400);
        }
    }

    private void applyPlace(BookableOfferEntity offer, UUID placeId, ProposedPlace proposed) {
        if (placeId != null) {
            if (places == null) {
                offer.attachPlace(placeId, offer.getLocationName(), offer.getLocationAddress(),
                        offer.getLocationLatitude(), offer.getLocationLongitude());
                return;
            }
            PlaceSummaryClient.PlaceSummary summary = places.requirePublished(placeId);
            offer.attachPlace(summary.id(), summary.name(), summary.address(), summary.latitude(),
                    summary.longitude());
            if (summary.countryCode() != null) {
                offer.setCountryCode(summary.countryCode());
            }
            return;
        }
        offer.proposePlace(proposed.name(), proposed.address(), proposed.latitude(), proposed.longitude());
    }

    private void requireOwnedImages(List<UUID> mediaIds, String actor) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return;
        }
        if (mediaIds.size() > BookableOfferEntity.MEDIA_MAXIMUM) {
            throw new BookingException("OFFER_MEDIA_TOO_MANY", "Au maximum 5 images par offre", 422);
        }
        if (mediaOwnership != null) {
            mediaOwnership.requireOwnedImages(mediaIds, actor);
        }
    }

    private void replaceGallery(UUID offerId, List<UUID> mediaIds) {
        if (mediaIds == null) {
            return;
        }
        media.deleteByOfferId(offerId);
        int position = 0;
        for (UUID mediaId : mediaIds.stream().distinct().toList()) {
            media.save(new BookableOfferMediaEntity(offerId, mediaId, position++));
        }
    }

    /**
     * Les champs fermés dès la première réservation.
     *
     * <p>Le type, le tarif, l'acompte, le délai, la tolérance et le lieu ne changent
     * plus : quelqu'un a réservé en voyant ces conditions. Titre, description et images
     * restent libres.</p>
     */
    private void refuseLockedChanges(BookableOfferEntity offer, UpdateOffer command) {
        List<String> refused = new ArrayList<>();
        if (command.unitPrice() != null && command.unitPrice().compareTo(offer.getUnitPrice()) != 0) {
            refused.add("unitPrice");
        }
        if (command.depositRate() != null && !command.depositRate().equals(offer.getDepositRate())) {
            refused.add("depositRate");
        }
        if (command.cancellationWindow() != null && command.cancellationWindow() != offer.getCancellationWindow()) {
            refused.add("cancellationWindow");
        }
        if (command.lateToleranceMinutes() != null
                && !command.lateToleranceMinutes().equals(offer.getLateToleranceMinutes())) {
            refused.add("lateToleranceMinutes");
        }
        if (command.placeId() != null && !command.placeId().equals(offer.getPlaceId())) {
            refused.add("placeId");
        }
        if (command.proposedPlace() != null) {
            refused.add("proposedPlace");
        }
        if (!refused.isEmpty()) {
            throw new BookingException("OFFER_LOCKED_AFTER_BOOKINGS",
                    "Ces champs ne changent plus apres la premiere reservation", 409,
                    Map.of("fields", refused));
        }
    }

    /**
     * Annonce à place-service le lieu signalé depuis cette offre.
     *
     * <p>Même charge utile qu'{@code event.place_proposed}, où {@code eventId} devient
     * {@code offerId} et où {@code subjectType} dit de quoi il s'agit. Passe par
     * l'outbox : écrit dans la même transaction que l'offre, donc jamais publié pour
     * une offre qui n'existe pas, et jamais perdu.</p>
     */
    private void publishPlaceProposed(BookableOfferEntity offer, ProposedPlace proposed, String correlation,
            String actor) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("subjectType", "OFFER");
        payload.put("offerId", offer.getId().toString());
        payload.put("partnerId", offer.getPartnerId() == null ? null : offer.getPartnerId().toString());
        payload.put("ownerUserId", actor);
        payload.put("name", proposed.name());
        payload.put("address", proposed.address());
        payload.put("city", proposed.city());
        payload.put("countryCode", offer.getCountryCode());
        payload.put("latitude", proposed.latitude());
        payload.put("longitude", proposed.longitude());
        payload.put("categoryId", proposed.categoryId());
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "offer.place_proposed",
                offer.getId().toString(), correlation, payload);
    }

    private Map<String, Object> offerPayload(BookableOfferEntity offer) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("offerId", offer.getId().toString());
        payload.put("partnerId", offer.getPartnerId() == null ? null : offer.getPartnerId().toString());
        payload.put("ownerUserId", offer.getOwnerUserId());
        payload.put("kind", offer.getKind().name());
        payload.put("title", offer.getTitle());
        payload.put("status", offer.getStatus().name());
        payload.put("placeId", offer.getPlaceId() == null ? null : offer.getPlaceId().toString());
        payload.put("unitPrice", offer.getUnitPrice());
        payload.put("currency", offer.getCurrency());
        payload.put("countryCode", offer.getCountryCode());
        return payload;
    }

    private OfferSummaryView summary(BookableOfferEntity offer, Instant nextSlot, Instant now) {
        List<UUID> gallery = gallery(offer.getId());
        return new OfferSummaryView(offer.getId(), offer.getKind(), offer.getTitle(), offer.getStatus(),
                gallery.isEmpty() ? null : gallery.get(0), offer.getLocationName(), offer.getUnitPrice(),
                offer.getCurrency(), nextSlot, bookings.countUpcomingByOffer(offer.getId(), now));
    }

    private OfferDetailView detail(BookableOfferEntity offer) {
        Instant now = Instant.now();
        List<UUID> gallery = gallery(offer.getId());
        return new OfferDetailView(offer.getId(), offer.getKind(), offer.getTitle(), offer.getDescription(),
                offer.getStatus(), gallery.isEmpty() ? null : gallery.get(0), gallery, offer.getPlaceId(),
                offer.getLocationName(), offer.getLocationAddress(), offer.getLocationLatitude(),
                offer.getLocationLongitude(), offer.getProposedPlaceStatus(), offer.getUnitPrice(),
                offer.getCurrency(), offer.getDepositRate(), offer.getCancellationWindow(),
                offer.getLateToleranceMinutes(), offer.getMaxPartySize(),
                bookings.countActiveByOffer(offer.getId()) > 0,
                slots.findNextOpenStart(offer.getId(), now),
                bookings.countUpcomingByOffer(offer.getId(), now), offer.getCountryCode());
    }

    private PublicOfferView publicView(BookableOfferEntity offer, List<OfferSlotView> slotViews) {
        List<UUID> gallery = gallery(offer.getId());
        return new PublicOfferView(offer.getId(), offer.getKind(), offer.getTitle(), offer.getDescription(),
                offer.getPartnerId(), gallery.isEmpty() ? null : gallery.get(0), gallery, offer.getPlaceId(),
                offer.getLocationName(), offer.getLocationAddress(), offer.getLocationLatitude(),
                offer.getLocationLongitude(), offer.getProposedPlaceStatus() == ProposedPlaceStatus.PENDING,
                offer.getUnitPrice(), offer.getCurrency(), offer.getDepositRate(), offer.getCancellationWindow(),
                offer.getLateToleranceMinutes(), offer.getMaxPartySize(), slotViews);
    }

    static OfferSlotView slotView(
            com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity slot) {
        return new OfferSlotView(slot.getId(), slot.getOfferId(), slot.getStartsAt(), slot.getEndsAt(),
                slot.getCapacity(), slot.getReservedCount(), slot.available(), slot.getStatus(),
                slot.getStatus() == com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN);
    }

    /** Le montant dû pour un groupe, selon le type d'offre. Utilisé par le palier 2. */
    public static BigDecimal amountFor(BookableOfferEntity offer, int partySize) {
        return offer.amountFor(partySize);
    }
}
