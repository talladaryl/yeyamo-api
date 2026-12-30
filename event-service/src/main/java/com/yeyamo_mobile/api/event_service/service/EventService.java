package com.yeyamo_mobile.api.event_service.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.event_service.dto.EventRequest;
import com.yeyamo_mobile.api.event_service.dto.EventParticipantResponse;
import com.yeyamo_mobile.api.event_service.dto.EventResponse;
import com.yeyamo_mobile.api.event_service.dto.PartnerEventSummaryResponse;
import com.yeyamo_mobile.api.event_service.dto.ProposedPlaceRequest;
import com.yeyamo_mobile.api.event_service.dto.EventStatusRequest;
import com.yeyamo_mobile.api.event_service.dto.EventSummaryResponse;
import com.yeyamo_mobile.api.event_service.dto.EventUpdateRequest;
import com.yeyamo_mobile.api.event_service.dto.EventInvitationResponse;
import com.yeyamo_mobile.api.event_service.dto.SocialDistributionRequest;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.enums.ProposedPlaceStatus;
import com.yeyamo_mobile.api.event_service.enums.EventVisibility;
import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.enums.SocialDistributionStatus;
import com.yeyamo_mobile.api.event_service.event.EventPublisher;
import com.yeyamo_mobile.api.event_service.exception.ApiException;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.models.EventRegistration;
import com.yeyamo_mobile.api.event_service.models.EventInvitation;
import com.yeyamo_mobile.api.event_service.models.EventCreateIdempotency;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;
import com.yeyamo_mobile.api.event_service.repository.EventInvitationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventCreateIdempotencyRepository;
import com.yeyamo_mobile.api.event_service.repository.PlaceReadModelRepository;
import com.yeyamo_mobile.api.event_service.models.PlaceReadModel;
import com.yeyamo_mobile.shared.country.CountryConfigClient;
import com.yeyamo_mobile.shared.country.CountryConfigClient.CountryFeature;
import com.yeyamo_mobile.shared.geography.GeographicFields;

@Service
@Transactional
public class EventService {

    private final EventRepository eventRepository;
    private final EventRegistrationRepository registrationRepository;
    private final EventPublisher eventPublisher;
    private final CountryConfigClient countries;
    private final PlaceReadModelRepository places;
    private final EventInvitationRepository invitations;
    private final EventCreateIdempotencyRepository idempotencyRecords;
    private final com.yeyamo_mobile.api.event_service.partner.PartnerStatusGuard partnerStatus;
    private final com.yeyamo_mobile.api.event_service.partner.TicketSummaryClient ticketSummaries;
    private final EventMediaRepository eventMedia;
    private final com.yeyamo_mobile.api.event_service.partner.MediaOwnershipClient mediaOwnership;
    private final com.yeyamo_mobile.api.event_service.partner.PlaceSummaryClient placeSummaries;

    public EventService(
            EventRepository eventRepository,
            EventRegistrationRepository registrationRepository,
            EventPublisher eventPublisher
    ) {
        this(eventRepository, registrationRepository, eventPublisher, null, null, null, null, null, null, null, null, null);
    }

    public EventService(
            EventRepository eventRepository,
            EventRegistrationRepository registrationRepository,
            EventPublisher eventPublisher,
            CountryConfigClient countries,
            PlaceReadModelRepository places
    ) {
        this(eventRepository, registrationRepository, eventPublisher, countries, places, null, null, null, null, null, null, null);
    }

    public EventService(
            EventRepository eventRepository,
            EventRegistrationRepository registrationRepository,
            EventPublisher eventPublisher,
            CountryConfigClient countries,
            PlaceReadModelRepository places,
            EventInvitationRepository invitations,
            EventCreateIdempotencyRepository idempotencyRecords
    ) {
        this(eventRepository, registrationRepository, eventPublisher, countries, places, invitations,
                idempotencyRecords, null, null, null, null, null);
    }

    @Autowired
    public EventService(
            EventRepository eventRepository,
            EventRegistrationRepository registrationRepository,
            EventPublisher eventPublisher,
            CountryConfigClient countries,
            PlaceReadModelRepository places,
            @Autowired(required = false) EventInvitationRepository invitations,
            @Autowired(required = false) EventCreateIdempotencyRepository idempotencyRecords,
            @Autowired(required = false) com.yeyamo_mobile.api.event_service.partner.PartnerStatusGuard partnerStatus,
            @Autowired(required = false) com.yeyamo_mobile.api.event_service.partner.TicketSummaryClient ticketSummaries,
            @Autowired(required = false) EventMediaRepository eventMedia,
            @Autowired(required = false) com.yeyamo_mobile.api.event_service.partner.MediaOwnershipClient mediaOwnership,
            @Autowired(required = false) com.yeyamo_mobile.api.event_service.partner.PlaceSummaryClient placeSummaries
    ) {
        this.placeSummaries = placeSummaries;
        this.mediaOwnership = mediaOwnership;
        this.partnerStatus = partnerStatus;
        this.ticketSummaries = ticketSummaries;
        this.eventMedia = eventMedia;
        this.eventRepository = eventRepository;
        this.registrationRepository = registrationRepository;
        this.eventPublisher = eventPublisher;
        this.countries = countries;
        this.places = places;
        this.invitations = invitations;
        this.idempotencyRecords = idempotencyRecords;
    }

    @Transactional(readOnly = true)
    public EventResponse getById(UUID id) {
        Event event = findEventOrThrow(id);
        return respond(event);
    }

    @Transactional(readOnly = true)
    public EventResponse getById(UUID id, String actor, boolean privileged) {
        Event event = findEventOrThrow(id);
        if (event.getVisibility() == EventVisibility.PRIVATE && !canAccess(event, actor, privileged)) {
            throw new ApiException("EVENT_PRIVATE", "Cet evenement est prive", HttpStatus.FORBIDDEN);
        }
        // Le partenaire garde la lecture de ses propres sorties ; le public, non.
        if (!privileged && !isOwner(event, actor) && eventRepository.isHiddenByPartnerStatus(id)) {
            throw new ApiException("OFFER_UNAVAILABLE", "Cette offre n'est plus disponible", HttpStatus.NOT_FOUND);
        }
        return respond(event);
    }

    /**
     * La reponse d'un evenement, galerie comprise.
     *
     * <p>Une seule lecture de plus, et l'ecran du partenaire n'a plus besoin d'une
     * seconde requete pour savoir quelles images il affiche ni dans quel ordre.</p>
     */
    private EventResponse respond(Event event) {
        return EventResponse.from(event, gallery(event.getId()));
    }

    private boolean isOwner(Event event, String actor) {
        return actor != null && actor.equals(event.getOwnerUserId());
    }

    /** Refuse une inscription a la sortie d'un partenaire qui n'accepte plus rien. */
    private void requireSellablePartner(UUID eventId) {
        if (eventRepository.isHiddenByPartnerStatus(eventId)) {
            throw new ApiException("PARTNER_UNAVAILABLE",
                    "Ce partenaire n'accepte plus de reservations pour le moment", HttpStatus.CONFLICT);
        }
    }

    @Transactional(readOnly = true)
    public List<EventSummaryResponse> findByPlaceId(UUID placeId, boolean publishedOnly) {
        // Les sorties d'un partenaire non approuve sont exclues dans la requete.
        List<Event> events = publishedOnly
                ? eventRepository.findVisibleByPlace(placeId, EventStatus.PUBLISHED, EventVisibility.PUBLIC)
                : eventRepository.findByPlaceIdOrderByStartAtAsc(placeId);
        return events.stream().map(EventSummaryResponse::from).toList();
    }

    /**
     * Les evenements visibles, pour un pays donne (T2-B 4.1).
     *
     * <p>Un seul critere, ecrit une seule fois dans
     * {@code EventRepository.findVisibleUpcoming} : publie, public, NON TERMINE
     * ({@code endAt >= maintenant}), et du pays du compte. Ce sont les memes
     * conditions pour le filtre « Evenements » d'Explorer et pour le rail
     * « Evenements a venir » -- ils appellent cette methode, et elle seule.</p>
     *
     * @param countryCode nul pour ne pas filtrer : les appelants qui n'ont pas de
     *   pays -- une composition de fiche, un test -- gardent le comportement
     *   d'avant.
     */
    @Transactional(readOnly = true)
    public List<EventSummaryResponse> findUpcoming(String countryCode) {
        return eventRepository
                .findVisibleUpcoming(EventStatus.PUBLISHED, EventVisibility.PUBLIC, Instant.now(), countryCode)
                .stream()
                .map(EventSummaryResponse::from)
                .toList();
    }

    public EventResponse create(EventRequest request, String correlationId, String actorId) {
        return create(request, correlationId, actorId, null);
    }

    public EventResponse create(EventRequest request, String correlationId, String actorId, String idempotencyKey) {
        String normalizedKey = idempotencyKey == null ? null : idempotencyKey.trim();
        if (idempotencyRecords != null && normalizedKey != null && !normalizedKey.isEmpty()) {
            Event existing = idempotencyRecords.findByOwnerUserIdAndIdempotencyKey(actorId, normalizedKey)
                    .flatMap(eventKey -> eventRepository.findById(eventKey.getEventId()))
                    .orElse(null);
            if (existing != null) {
                org.slf4j.LoggerFactory.getLogger(EventService.class).info(
                        "event=OUTING_CREATE_IDEMPOTENT_REPLAY outingId={} ownerId={} correlationId={}", existing.getId(), actorId, correlationId);
                return respond(existing);
            }
        }
        boolean partnerEvent = request.getOrganizerType() == OrganizerType.PARTNER;
        UUID resolvedPartnerId = null;
        /* F2.2 : le type de chaque media, rendu par la verification de propriete. */
        java.util.Map<UUID, String> mediaTypes = java.util.Map.of();
        if (partnerEvent) {
            if (partnerStatus == null) {
                throw new ApiException("DEPENDENCY_UNAVAILABLE",
                        "Le statut partenaire ne peut pas etre verifie", HttpStatus.SERVICE_UNAVAILABLE);
            }
            // Le serveur decide du partenaire : un partnerId envoye par le client est ignore.
            resolvedPartnerId = partnerStatus.approvedPartnerId(actorId);
            validatePartnerEvent(request.getTitle(), request.getDescription(), request.getMediaIds());
            // F2.2 : la verification rend le type de chaque media ; on le garde.
            mediaTypes = requireOwnedMediaTypes(request.getMediaIds(), actorId);
            requireExactlyOnePlace(request.getPlaceId(), request.getProposedPlace(),
                    request.getLocationName(), request.getLocationAddress());
        } else if (request.getCapacity() == null) {
            throw new ApiException("CAPACITY_REQUIRED",
                    "La capacite est obligatoire pour une sortie", HttpStatus.BAD_REQUEST);
        }
        validateDates(request.getStartAt(), request.getEndAt());
        if (request.getCapacity() != null) {
            validateCapacity(request.getCapacity(), 0);
        }
        GeographicFields geography = geography(request);
        validateCountryFeatures(request, geography);
        if (!request.isVirtual() && request.getPlaceId() == null && request.getLocationName() == null
                && request.getProposedPlace() == null) {
            throw new ApiException("PLACE_REQUIRED", "Un événement physique doit être associé à un lieu", HttpStatus.BAD_REQUEST);
        }
        validateLocation(request, partnerEvent);
        validatePlace(request, partnerEvent);

        Event event = new Event();
        event.setPlaceId(request.getPlaceId());
        event.setOwnerUserId(actorId);
        event.setTitle(request.getTitle());
        event.setDescription(request.getDescription());
        event.setLocationName(blankToNull(request.getLocationName()));
        event.setLocationAddress(blankToNull(request.getLocationAddress()));
        event.setLocationLatitude(request.getLocationLatitude());
        event.setLocationLongitude(request.getLocationLongitude());
        event.setLocationPlaceId(blankToNull(request.getLocationPlaceId()));
        // Un lieu publie fait foi : ses coordonnees remplacent celles du client.
        if (request.getPlaceId() != null) {
            copyFromPublishedPlace(event, request.getPlaceId());
        } else if (request.getProposedPlace() != null) {
            applyProposedPlace(event, request.getProposedPlace());
        }
        event.setVisibility(request.getVisibility() == null ? EventVisibility.PUBLIC : request.getVisibility());
        event.setAllowUninvitedParticipants(request.isAllowUninvitedParticipants());
        event.setCommentsParticipantsOnly(request.isCommentsParticipantsOnly());
        event.setShowParticipants(request.isShowParticipants());
        event.setSharingEnabled(request.isSharingEnabled());
        applySocialDistributionIntent(event, request.getSocialDistribution());
        event.setCoverMediaId(request.getCoverMediaId());
        event.setStartAt(request.getStartAt());
        event.setEndAt(request.getEndAt());
        event.setCapacity(request.getCapacity());
        // The public user-facing endpoint creates a grand-public outing. It is
        // published immediately; the separate admin flow keeps its own
        // moderation semantics. Public outings always enter the canonical
        // Feed/Story distribution pipeline rather than relying on a mobile
        // optimistic card.
        event.setOrganizerType(partnerEvent ? OrganizerType.PARTNER : OrganizerType.EXPLORER);
        // T2-C 2.3 : la frontiere sortie/evenement est posee ICI, une fois, et
        // persistee -- plus aucune lecture n'a a la rededuire.
        event.setActivityKind(partnerEvent
                ? com.yeyamo_mobile.api.event_service.enums.ActivityKind.EVENT
                : com.yeyamo_mobile.api.event_service.enums.ActivityKind.OUTING);
        event.setPartnerId(resolvedPartnerId);
        // Un evenement de partenaire nait en brouillon, meme public : il ne se publie
        // que par sa propre route, qui verifie billetterie et images.
        boolean immediatePublicOuting = !partnerEvent && event.getVisibility() == EventVisibility.PUBLIC;
        if (immediatePublicOuting) {
            applySocialDistributionIntent(event, new SocialDistributionRequest(true, true));
            markSocialDistributionProcessing(event);
        }
        // T2-C 1.3 : PENDING_REVIEW est le seul statut d'attente ecrit desormais.
        event.setStatus(partnerEvent ? EventStatus.DRAFT
                : immediatePublicOuting ? EventStatus.PUBLISHED : EventStatus.PENDING_REVIEW);
        ProposedPlaceRequest proposal = partnerEvent ? request.getProposedPlace() : null;
        event.setRegisteredCount(0);
        event.setVirtual(request.isVirtual());
        event.setAccessibleCountries(request.getAccessibleCountries() == null ? new java.util.HashSet<>() : new java.util.HashSet<>(request.getAccessibleCountries()));
        event.setGeography(geography);

        Event saved = eventRepository.save(event);
        /*
         * F2.2. LA GALERIE EST ENREGISTREE A LA CREATION, et elle ne l'etait pas.
         *
         * <p><strong>Le defaut ferme.</strong> `create` VALIDAIT `request.getMediaIds()`
         * -- `validatePartnerEvent` exige au moins un media -- puis ne posait que
         * `coverMediaId`. Seul `update` appelait `replaceGallery`. Un partenaire qui
         * creait son evenement avec cinq photos en un seul envoi n'avait donc AUCUNE
         * ligne dans `event_media` : la galerie n'apparaissait qu'apres une
         * modification ulterieure.</p>
         *
         * <p>Trois consequences, toutes constatees en lisant le code :</p>
         * <ul>
         *   <li>`gallery()` rendait une liste vide, donc `EventResponse.mediaIds`
         *       aussi, donc le carrousel de F1.2 ne montrait que la couverture ;</li>
         *   <li>la publication automatique de F1.6 ne portait que la couverture,
         *       pour la meme raison ;</li>
         *   <li>`publish()` appelle `requireOwnedMedia(gallery(id), ...)` : sur une
         *       galerie vide, ce controle ne verifiait RIEN.</li>
         * </ul>
         *
         * <p><strong>Apres `save`, et c'est obligatoire.</strong> L'identifiant est
         * genere par la base (`@GeneratedValue(strategy = UUID)`), donc
         * `event.getId()` est nul avant l'ecriture et `EventMedia` ne pourrait pas
         * s'y rattacher. `update` peut l'appeler avant parce que l'evenement y a
         * deja son identifiant.</p>
         */
        replaceGallery(saved, request.getMediaIds());
        applyCoverMediaType(saved, mediaTypes);
        if (idempotencyRecords != null && normalizedKey != null && !normalizedKey.isEmpty()) {
            idempotencyRecords.save(EventCreateIdempotency.create(actorId, normalizedKey, saved.getId()));
        }
        eventPublisher.publishCreated(saved, correlationId, actorId);
        if (proposal != null) {
            eventPublisher.publishPlaceProposed(saved, proposal, correlationId, actorId);
        }
        if (immediatePublicOuting) {
            eventPublisher.publishPublished(saved, correlationId, actorId);
        }
        org.slf4j.LoggerFactory.getLogger(EventService.class).info(
                "event=OUTING_CREATED outingId={} ownerId={} status={} feedDistribution={} storyDistribution={} correlationId={}",
                saved.getId(), actorId, saved.getStatus(), saved.getFeedDistributionStatus(), saved.getStoryDistributionStatus(), correlationId);
        return respond(saved);
    }

    public EventResponse update(UUID id, EventUpdateRequest request, String correlationId, String actorId) {
        Event event = findEventOrThrow(id);
        requireOwner(event, actorId, false);
        ensureModifiable(event);

        enforcePartnerLocks(event, request, false);
        validateDates(request.getStartAt(), request.getEndAt());
        if (request.getCapacity() != null) {
            validateCapacity(request.getCapacity(), event.getRegisteredCount());
        }

        event.setTitle(request.getTitle());
        event.setDescription(request.getDescription());
        event.setCoverMediaId(request.getCoverMediaId());
        event.setStartAt(request.getStartAt());
        event.setEndAt(request.getEndAt());
        event.setCapacity(request.getCapacity());
        if (request.getSocialDistribution() != null) {
            updateSocialDistributionIntent(event, request.getSocialDistribution());
        }

        java.util.Map<UUID, String> updateMediaTypes = java.util.Map.of();
        if (event.getOrganizerType() == OrganizerType.PARTNER) {
            // F2.2 : meme verification, et on garde les types qu'elle rend.
            updateMediaTypes = requireOwnedMediaTypes(request.getMediaIds(), event.getOwnerUserId());
            applyPlaceChange(event, request);
        }
        replaceGallery(event, request.getMediaIds());
        applyCoverMediaType(event, updateMediaTypes);
        Event saved = eventRepository.save(event);
        if (event.getOrganizerType() == OrganizerType.PARTNER && request.getProposedPlace() != null) {
            eventPublisher.publishPlaceProposed(saved, request.getProposedPlace(), correlationId, actorId);
        }
        eventPublisher.publishUpdated(saved, correlationId, actorId);
        return respond(saved);
    }

    public EventResponse updateStatus(UUID id, EventStatusRequest request, String correlationId, String actorId) {
        return updateStatus(id, request, correlationId, actorId, true);
    }

    public EventResponse updateStatus(UUID id, EventStatusRequest request, String correlationId, String actorId, boolean privileged) {
        Event event = findEventForUpdateOrThrow(id);
        requireOwner(event, actorId, privileged);
        EventStatus currentStatus = event.getStatus();
        EventStatus newStatus = request.getStatus();

        if (!privileged && newStatus == EventStatus.CANCELLED
                && event.getOrganizerType() == OrganizerType.PARTNER) {
            throw new ApiException("EVENT_CANCEL_ADMIN_ONLY",
                    "Seule l'equipe YeYamo peut annuler un evenement de partenaire",
                    HttpStatus.FORBIDDEN);
        }
        if (!privileged && newStatus == EventStatus.PUBLISHED) {
            throw new ApiException("EVENT_PUBLICATION_REVIEW_REQUIRED", "La publication d'une sortie requiert une moderation", HttpStatus.FORBIDDEN);
        }

        if (currentStatus == newStatus) {
            return respond(event);
        }

        validateStatusTransition(currentStatus, newStatus);

        if (newStatus == EventStatus.PUBLISHED) {
            markSocialDistributionProcessing(event);
        }
        event.setStatus(newStatus);
        Event saved = eventRepository.save(event);

        switch (newStatus) {
            case PUBLISHED -> eventPublisher.publishPublished(saved, correlationId, actorId);
            case CANCELLED -> {
                eventPublisher.publishCancelled(saved, correlationId, actorId);
                publishToParticipants("event.participants.cancelled", saved, correlationId, actorId);
            }
            case COMPLETED -> {
                eventPublisher.publishCompleted(saved, correlationId, actorId);
                publishToParticipants("event.participants.completed", saved, correlationId, actorId);
            }
            default -> eventPublisher.publishUpdated(saved, correlationId, actorId);
        }

        return respond(saved);
    }

    public EventResponse register(UUID eventId, String userId) {
        Event event = findEventForUpdateOrThrow(eventId);
        requireSellablePartner(eventId);
        requireOuting(event);
        ensureRegisterable(event);
        if (!event.isAllowUninvitedParticipants() && (invitations == null || !invitations.existsByEventIdAndUserId(eventId, userId))) {
            throw new ApiException("EVENT_INVITATION_REQUIRED", "Une invitation est requise pour cet evenement", HttpStatus.FORBIDDEN);
        }

        var existingRegistration = registrationRepository.findByEventIdAndUserId(eventId, userId);
        if (existingRegistration.filter(r -> r.getStatus() == RegistrationStatus.CONFIRMED).isPresent()) {
            throw new ApiException("ALREADY_REGISTERED", "Utilisateur deja inscrit a cet evenement", HttpStatus.CONFLICT);
        }
        EventRegistration registration = existingRegistration.orElseGet(() -> {
                    EventRegistration created = new EventRegistration();
                    created.setEvent(event);
                    created.setUserId(userId);
                    return created;
                });

        registration.setStatus(RegistrationStatus.CONFIRMED);
        registrationRepository.save(registration);

        event.setRegisteredCount(event.getRegisteredCount() + 1);
        Event saved = eventRepository.save(event);
        eventPublisher.publishTargeted("event.registration.created", saved, recipients(saved.getOwnerUserId()), null,
                userId, Map.of("registrationUserId", userId));
        return respond(saved);
    }

    public EventResponse unregister(UUID eventId, String userId) {
        Event event = findEventForUpdateOrThrow(eventId);
        requireOuting(event);

        EventRegistration registration = registrationRepository.findByEventIdAndUserId(eventId, userId)
                .orElseThrow(() -> new ApiException(
                        "REGISTRATION_NOT_FOUND",
                        "Inscription introuvable pour cet utilisateur",
                        HttpStatus.NOT_FOUND
                ));

        if (registration.getStatus() != RegistrationStatus.CONFIRMED) {
            throw new ApiException("REGISTRATION_NOT_ACTIVE", "Aucune inscription active pour cet utilisateur", HttpStatus.BAD_REQUEST);
        }

        registration.setStatus(RegistrationStatus.CANCELLED);
        registrationRepository.save(registration);

        event.setRegisteredCount(Math.max(0, event.getRegisteredCount() - 1));
        Event saved = eventRepository.save(event);
        eventPublisher.publishTargeted("event.registration.cancelled", saved, recipients(saved.getOwnerUserId()), null,
                userId, Map.of("registrationUserId", userId));
        return respond(saved);
    }

    @Transactional(readOnly = true)
    public List<EventSummaryResponse> findRegisteredByUser(String userId, int limit) {
        return registrationRepository.findByUserIdAndStatusOrderByRegisteredAtDesc(
                        userId, RegistrationStatus.CONFIRMED,
                        org.springframework.data.domain.PageRequest.of(0, Math.max(1, Math.min(100, limit))))
                .stream()
                .map(EventRegistration::getEvent)
                .map(EventSummaryResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<EventParticipantResponse> findParticipants(UUID eventId, int limit) {
        findEventOrThrow(eventId);
        return registrationRepository.findByEventIdAndStatusOrderByRegisteredAtAsc(
                        eventId, RegistrationStatus.CONFIRMED,
                        org.springframework.data.domain.PageRequest.of(0, Math.max(1, Math.min(200, limit))))
                .stream()
                .map(EventParticipantResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<EventResponse> findOrganizedByUser(String userId, Pageable pageable) {
        return eventRepository.findByOwnerUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(EventResponse::from);
    }

    @Transactional(readOnly = true)
    public List<EventParticipantResponse> findParticipants(UUID eventId, int limit, String actor, boolean privileged) {
        Event event = findEventOrThrow(eventId);
        if (!event.isShowParticipants() && !canAccess(event, actor, privileged)) {
            throw new ApiException("EVENT_PARTICIPANTS_PRIVATE", "La liste des participants est privee", HttpStatus.FORBIDDEN);
        }
        if (event.isShowParticipants() && !canAccess(event, actor, privileged)) {
            throw new ApiException("EVENT_PARTICIPANTS_FORBIDDEN", "Acces aux participants refuse", HttpStatus.FORBIDDEN);
        }
        return findParticipants(eventId, limit);
    }

    @Transactional
    public EventInvitationResponse invite(UUID eventId, String inviteeUserId, String actor, boolean privileged) {
        Event event = findEventForUpdateOrThrow(eventId);
        requireOwner(event, actor, privileged);
        if (inviteeUserId.equals(actor)) throw new ApiException("EVENT_INVITATION_INVALID", "L'organisateur ne peut pas etre invite", HttpStatus.BAD_REQUEST);
        if (invitations == null) throw new ApiException("EVENT_INVITATIONS_UNAVAILABLE", "Les invitations ne sont pas disponibles", HttpStatus.SERVICE_UNAVAILABLE);
        EventInvitation invitation = invitations.findByEventIdAndUserId(eventId, inviteeUserId)
                .orElseGet(() -> invitations.save(EventInvitation.create(eventId, inviteeUserId, actor)));
        eventPublisher.publishTargeted("event.invitation.created", event, List.of(inviteeUserId), null, actor,
                Map.of("invitedBy", actor));
        return EventInvitationResponse.from(invitation);
    }

    @Transactional(readOnly = true)
    public List<EventInvitationResponse> invitations(UUID eventId, String actor, boolean privileged) {
        Event event = findEventOrThrow(eventId);
        requireOwner(event, actor, privileged);
        if (invitations == null) throw new ApiException("EVENT_INVITATIONS_UNAVAILABLE", "Les invitations ne sont pas disponibles", HttpStatus.SERVICE_UNAVAILABLE);
        return invitations.findByEventIdOrderByCreatedAtAsc(eventId).stream().map(EventInvitationResponse::from).toList();
    }

    @Transactional
    public void revokeInvitation(UUID eventId, String inviteeUserId, String actor, boolean privileged) {
        Event event = findEventForUpdateOrThrow(eventId);
        requireOwner(event, actor, privileged);
        if (invitations == null) throw new ApiException("EVENT_INVITATIONS_UNAVAILABLE", "Les invitations ne sont pas disponibles", HttpStatus.SERVICE_UNAVAILABLE);
        invitations.findByEventIdAndUserId(eventId, inviteeUserId).ifPresent(invitations::delete);
    }

    private Event findEventOrThrow(UUID id) {
        return eventRepository.findById(id)
                .orElseThrow(() -> new ApiException("EVENT_NOT_FOUND", "Evenement introuvable", HttpStatus.NOT_FOUND));
    }

    private Event findEventForUpdateOrThrow(UUID id) {
        return eventRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException("EVENT_NOT_FOUND", "Evenement introuvable", HttpStatus.NOT_FOUND));
    }

    private void validateDates(Instant startAt, Instant endAt) {
        if (!endAt.isAfter(startAt)) {
            throw new ApiException("INVALID_DATES", "La date de fin doit etre posterieure a la date de debut", HttpStatus.BAD_REQUEST);
        }
    }

    /**
     * « Mes evenements », par portee. {@code upcoming} = publies non termines,
     * {@code draft} = brouillons, {@code past} = termines ou annules.
     */
    @Transactional(readOnly = true)
    public java.util.List<PartnerEventSummaryResponse> organizedByPartner(String actorId, String scope) {
        if (partnerStatus == null) {
            throw new ApiException("DEPENDENCY_UNAVAILABLE",
                    "Le statut partenaire ne peut pas etre verifie", HttpStatus.SERVICE_UNAVAILABLE);
        }
        UUID partnerId = partnerStatus.approvedPartnerId(actorId);
        Instant now = Instant.now();
        String wanted = scope == null ? "upcoming" : scope.toLowerCase(java.util.Locale.ROOT);
        return eventRepository.findByPartnerIdOrderByStartAtDesc(partnerId).stream()
                .filter(event -> matchesScope(event, wanted, now))
                .map(event -> summarize(event, now))
                .toList();
    }

    private boolean matchesScope(Event event, String scope, Instant now) {
        // T2-C 5.1 : la MEME regle que partout ailleurs. Elle etait ecrite ici et
        // dans `summarize`, et nulle part d'autre -- c'est ce qui a laisse le
        // detail public et la garde d'inscription ignorer la date de fin.
        boolean finished = event.isClosedAt(now);
        return switch (scope) {
            case "draft" -> event.getStatus() == EventStatus.DRAFT;
            case "past" -> event.getStatus() == EventStatus.CANCELLED
                    || (event.getStatus() == EventStatus.PUBLISHED && finished);
            default -> event.getStatus() == EventStatus.PUBLISHED && !finished;
        };
    }

    private PartnerEventSummaryResponse summarize(Event event, Instant now) {
        boolean finished = event.isClosedAt(now);
        EventStatus presented = event.getStatus() == EventStatus.PUBLISHED && finished
                ? EventStatus.COMPLETED : event.getStatus();
        // Une lecture ne doit pas echouer si la billetterie est muette.
        Long sold = ticketSummaries == null ? null
                : ticketSummaries.find(event.getId()).map(summary -> summary.issuedCount()).orElse(null);
        return new PartnerEventSummaryResponse(event.getId(), event.getTitle(), event.getStatus(), presented,
                event.getStartAt(), event.getEndAt(), event.getPlaceId(), event.getLocationName(),
                event.getCoverMediaId(), event.getCapacity(), sold);
    }

    // ------------------------------------------------- evenement de partenaire

    /** Titre, description et galerie d'un evenement de partenaire. */
    private void validatePartnerEvent(String title, String description, java.util.List<UUID> mediaIds) {
        String trimmed = title == null ? "" : title.trim();
        if (trimmed.length() < 3 || trimmed.length() > 120) {
            throw new ApiException("EVENT_TITLE_INVALID",
                    "Le titre doit compter de 3 a 120 caracteres", HttpStatus.BAD_REQUEST);
        }
        if (description != null && description.length() > 5000) {
            throw new ApiException("EVENT_DESCRIPTION_TOO_LONG",
                    "La description ne peut pas depasser 5 000 caracteres", HttpStatus.BAD_REQUEST);
        }
        if (mediaIds != null && mediaIds.size() > com.yeyamo_mobile.api.event_service.models.EventMedia.MAXIMUM) {
            throw new ApiException("EVENT_MEDIA_TOO_MANY",
                    "Au maximum 5 images par evenement", HttpStatus.BAD_REQUEST);
        }
    }

    // ------------------------------------------------------------------- lieu

    /**
     * Un evenement de partenaire a besoin d'un lieu, et d'un seul : soit un lieu de
     * YeYamo, soit un lieu qu'il signale. Les deux ensemble n'ont pas de sens.
     */
    private void requireExactlyOnePlace(UUID placeId, ProposedPlaceRequest proposed, String locationName,
            String locationAddress) {
        if (placeId != null && proposed != null) {
            throw new ApiException("EVENT_PLACE_CONFLICT",
                    "Choisissez un lieu existant ou un nouveau lieu, pas les deux", HttpStatus.BAD_REQUEST);
        }
        boolean freeForm = locationName != null && !locationName.isBlank()
                && locationAddress != null && !locationAddress.isBlank();
        if (placeId == null && proposed == null && !freeForm) {
            throw new ApiException("EVENT_PLACE_REQUIRED",
                    "Choisissez un lieu pour votre evenement", HttpStatus.BAD_REQUEST);
        }
    }

    /** Recopie le lieu publie sur l'evenement, pour qu'il s'affiche sans dependance. */
    private void copyFromPublishedPlace(Event event, UUID placeId) {
        if (placeSummaries == null) {
            return;
        }
        // G2.3. Le partenaire de l'evenement est passe : c'est lui qui permet de
        // distinguer « ce lieu ne vous appartient pas » des autres refus.
        var place = placeSummaries.requireUsable(placeId, event.getPartnerId());
        event.setPlaceId(place.id());
        event.setLocationName(place.name());
        event.setLocationAddress(place.address());
        if (place.latitude() != null) event.setLocationLatitude(place.latitude());
        if (place.longitude() != null) event.setLocationLongitude(place.longitude());
        // La reference de la recherche d'adresse ne vaut que tant que l'adresse stockee
        // vient d'elle : un lieu de YeYamo qui prend le relais l'efface.
        event.setLocationPlaceId(null);
        event.setProposedPlaceStatus(null);
    }

    /**
     * Le lieu signale est recopie sur l'evenement, qui est donc affichable tout de
     * suite ; le lieu lui-meme attend une validation.
     */
    private void applyProposedPlace(Event event, ProposedPlaceRequest proposed) {
        event.setPlaceId(null);
        event.setLocationName(proposed.name());
        event.setLocationAddress(proposed.address());
        event.setLocationLatitude(proposed.latitude());
        event.setLocationLongitude(proposed.longitude());
        event.setLocationPlaceId(null);
        event.setProposedPlaceStatus(ProposedPlaceStatus.PENDING);
    }

    /** Applique la decision prise sur un lieu propose. */
    @Transactional
    public void applyPlaceDecision(UUID eventId, UUID placeId, ProposedPlaceStatus status) {
        Event event = eventRepository.findById(eventId).orElse(null);
        if (event == null) {
            return;
        }
        if (status == ProposedPlaceStatus.REJECTED) {
            // L'evenement garde son adresse et reste visible : c'est le lieu qui
            // n'entre pas au catalogue, pas l'evenement qui disparait.
            event.setProposedPlaceStatus(ProposedPlaceStatus.REJECTED);
            eventRepository.save(event);
            return;
        }
        event.setProposedPlaceStatus(status);
        if (placeId != null && placeSummaries != null) {
            try {
                /*
                 * G2.3. Le meme controle qu'a la creation : ce chemin RATTACHE un
                 * lieu a un evenement apres la decision de moderation, donc la
                 * propriete y compte autant. Un refus est deja rattrape juste en
                 * dessous -- l'evenement garde son adresse et reste visible.
                 */
                var place = placeSummaries.requireUsable(placeId, event.getPartnerId());
                event.setPlaceId(place.id());
                event.setLocationName(place.name());
                event.setLocationAddress(place.address());
                if (place.latitude() != null) event.setLocationLatitude(place.latitude());
                if (place.longitude() != null) event.setLocationLongitude(place.longitude());
                event.setLocationPlaceId(null);
            } catch (ApiException unavailable) {
                // Le rattachement attendra : l'evenement garde son adresse.
                org.slf4j.LoggerFactory.getLogger(EventService.class).warn(
                        "event=EVENT_PLACE_ATTACH_POSTPONED eventId={} placeId={} code={}",
                        eventId, placeId, unavailable.getCode());
                eventRepository.save(event);
                return;
            }
        } else if (placeId != null) {
            event.setPlaceId(placeId);
        }
        eventRepository.save(event);
    }

    /**
     * Chaque media doit exister, appartenir a l'appelant, etre d'un type
     * affichable -- image ou VIDEO depuis T2-D 4.1 -- et etre utilisable. Sans
     * client configure, aucun controle n'est fait : c'est le cas des tests
     * unitaires qui construisent le service a la main.
     */
    private void requireOwnedMedia(java.util.List<UUID> mediaIds, String ownerUserId) {
        requireOwnedMediaTypes(mediaIds, ownerUserId);
    }

    /**
     * Le meme garde, mais il REND le type de chaque media (F2.2).
     *
     * <p>Sans client configure -- les tests unitaires qui construisent le service a
     * la main -- il rend une carte VIDE et ne verifie rien, exactement comme
     * avant. Le type de la couverture reste alors nul, et l'application n'affiche
     * aucun badge : le bon defaut.</p>
     */
    private java.util.Map<UUID, String> requireOwnedMediaTypes(
            java.util.List<UUID> mediaIds, String ownerUserId) {
        if (mediaOwnership == null || mediaIds == null || mediaIds.isEmpty()) {
            return java.util.Map.of();
        }
        return mediaOwnership.requireOwnedMediaTypes(mediaIds, ownerUserId);
    }

    /**
     * Pose la nature de la couverture, si on la connait (F2.2).
     *
     * <p>Ne l'EFFACE jamais : un type deja connu survit a une modification qui ne
     * change pas la couverture. C'est la meme prudence que pour les champs
     * proteges -- on ne remplace une valeur que par une valeur, jamais par du
     * vide.</p>
     */
    private void applyCoverMediaType(Event event, java.util.Map<UUID, String> types) {
        UUID cover = event.getCoverMediaId();
        if (cover == null || types == null || types.isEmpty()) {
            return;
        }
        String type = types.get(cover);
        if (type != null) {
            event.setCoverMediaType(type);
        }
    }

    /**
     * Remplace la galerie. La position 0 devient {@code coverMediaId}, pour que les
     * lectures existantes continuent de trouver une couverture sans changement.
     *
     * <p><strong>G0.2 — pourquoi le {@code flush} est indispensable.</strong> La
     * table porte {@code CONSTRAINT uk_event_media_position UNIQUE (event_id,
     * position)} ({@code V13__partner_events.sql:26}). Le retrait derive
     * {@code deleteByEventId} CHARGE les lignes puis les retire du contexte : les
     * {@code DELETE} ne sont pas emis tout de suite, ils sont mis en file. Or la
     * file d'actions d'Hibernate a un ordre FIXE, et les insertions y passent
     * avant les suppressions ({@code EntityInsertAction} precede
     * {@code EntityDeleteAction}). L'insertion de la nouvelle ligne en position 0
     * rencontrait donc l'ancienne, encore presente :
     * {@code duplicate key value violates unique constraint
     * "uk_event_media_position", Key (event_id, position)=(..., 0) already exists}.
     * C'est le 500 de {@code PUT /events/{id}} — R29, R30, R33 et R34 de la
     * recette du 30/12.</p>
     *
     * <p><strong>Ce qui n'a pas ete fait, et pourquoi.</strong> Rendre la
     * contrainte differable demanderait une migration et affaiblirait la garantie
     * pour tout le monde. Un {@code @Modifying @Query} en suppression de masse
     * partirait bien avant les insertions, mais contournerait le contexte de
     * persistance et y laisserait des entites perimees. Le {@code flush} garde la
     * contrainte, garde le contexte coherent, et tient dans une seule
     * transaction : si une insertion echoue, la suppression est annulee avec
     * elle.</p>
     */
    private void replaceGallery(Event event, java.util.List<UUID> mediaIds) {
        if (eventMedia == null || mediaIds == null) {
            return;
        }
        eventMedia.deleteByEventId(event.getId());
        // Les DELETE partent MAINTENANT, avant la moindre insertion.
        eventMedia.flush();
        int position = 0;
        for (UUID mediaId : mediaIds.stream().distinct().toList()) {
            eventMedia.save(new com.yeyamo_mobile.api.event_service.models.EventMedia(event.getId(), mediaId, position));
            if (position == 0) {
                event.setCoverMediaId(mediaId);
            }
            position++;
        }
    }

    @Transactional(readOnly = true)
    public java.util.List<UUID> gallery(UUID eventId) {
        if (eventMedia == null) {
            return java.util.List.of();
        }
        return eventMedia.findByEventIdOrderByPositionAsc(eventId).stream()
                .map(com.yeyamo_mobile.api.event_service.models.EventMedia::getMediaId).toList();
    }

    /**
     * Publie un evenement de partenaire. Exige au moins un type de billet actif et
     * au moins un MEDIA : sans l'un ou l'autre, la page publique serait vide ou
     * invendable.
     *
     * <p>T2-D 4.4 : une VIDEO compte comme media. Le comptage porte sur les lignes
     * de {@code event_media}, sans regarder leur type, donc cette regle etait
     * deja juste -- c'est l'ACCEPTATION d'une video qui manquait, et elle etait
     * refusee par {@code MediaOwnershipClient}.</p>
     */
    @Transactional
    public EventResponse publish(UUID id, String actorId, String correlationId) {
        Event event = findEventForUpdateOrThrow(id);
        requirePartnerOwner(event, actorId);
        if (event.getStatus() == EventStatus.PUBLISHED) {
            return respond(event);
        }
        java.util.List<String> missing = new java.util.ArrayList<>();
        var summary = ticketSummaries == null ? null : ticketSummaries.require(id);
        if (summary == null || summary.activeTypeCount() == 0) {
            missing.add("TICKET_TYPE");
        }
        if (eventMedia == null || eventMedia.countByEventId(id) == 0) {
            missing.add("MEDIA");
        }
        if (!missing.isEmpty()) {
            throw new ApiException("EVENT_PUBLISH_REQUIREMENTS_MISSING",
                    "Il manque des elements pour publier cet evenement",
                    HttpStatus.UNPROCESSABLE_ENTITY, java.util.Map.of("missing", missing));
        }
        // Un media retire de media-service entre le brouillon et la publication ne
        // doit pas se retrouver sur une page publique.
        requireOwnedMedia(gallery(id), event.getOwnerUserId());
        if (!event.getStartAt().isAfter(Instant.now())) {
            throw new ApiException("EVENT_START_IN_PAST",
                    "La date de debut doit etre dans le futur", HttpStatus.BAD_REQUEST);
        }
        validateStatusTransition(event.getStatus(), EventStatus.PUBLISHED, true);
        event.setStatus(EventStatus.PUBLISHED);
        requestSocialDistributionOnce(event);
        Event saved = eventRepository.save(event);
        eventPublisher.publishPublished(saved, correlationId, actorId);
        return respond(saved);
    }

    /** Retour en brouillon, impossible des qu'un billet a ete emis. */
    @Transactional
    public EventResponse unpublish(UUID id, String actorId, String correlationId) {
        Event event = findEventForUpdateOrThrow(id);
        requirePartnerOwner(event, actorId);
        var summary = ticketSummaries == null ? null : ticketSummaries.require(id);
        if (summary != null && summary.hasSales()) {
            throw lockedAfterSales(java.util.List.of("status"));
        }
        validateStatusTransition(event.getStatus(), EventStatus.DRAFT, true);
        event.setStatus(EventStatus.DRAFT);
        return respond(eventRepository.save(event));
    }

    private void requirePartnerOwner(Event event, String actorId) {
        if (event.getOrganizerType() != OrganizerType.PARTNER) {
            throw new ApiException("EVENT_NOT_PARTNER_OWNED",
                    "Cette route ne concerne que les evenements de partenaire", HttpStatus.CONFLICT);
        }
        if (partnerStatus == null) {
            throw new ApiException("DEPENDENCY_UNAVAILABLE",
                    "Le statut partenaire ne peut pas etre verifie", HttpStatus.SERVICE_UNAVAILABLE);
        }
        UUID partnerId = partnerStatus.approvedPartnerId(actorId);
        if (!partnerId.equals(event.getPartnerId())) {
            throw new ApiException("EVENT_NOT_FOUND", "Evenement introuvable", HttpStatus.NOT_FOUND);
        }
    }

    private static boolean changed(String requested, String current) {
        return requested != null && !requested.isBlank() && !requested.equals(current);
    }

    /** Applique un changement de lieu, une fois les verrous passes. */
    private void applyPlaceChange(Event event, EventUpdateRequest request) {
        if (request.getPlaceId() != null && request.getProposedPlace() != null) {
            throw new ApiException("EVENT_PLACE_CONFLICT",
                    "Choisissez un lieu existant ou un nouveau lieu, pas les deux", HttpStatus.BAD_REQUEST);
        }
        if (request.getPlaceId() != null) {
            copyFromPublishedPlace(event, request.getPlaceId());
            return;
        }
        if (request.getProposedPlace() != null) {
            applyProposedPlace(event, request.getProposedPlace());
            return;
        }
        if (request.getLocationName() != null && !request.getLocationName().isBlank()) {
            event.setLocationName(request.getLocationName());
        }
        if (request.getLocationAddress() != null && !request.getLocationAddress().isBlank()) {
            event.setLocationAddress(request.getLocationAddress());
        }
        if (request.getLocationLatitude() != null) event.setLocationLatitude(request.getLocationLatitude());
        if (request.getLocationLongitude() != null) event.setLocationLongitude(request.getLocationLongitude());
        if (blankToNull(request.getLocationPlaceId()) != null)
            event.setLocationPlaceId(blankToNull(request.getLocationPlaceId()));
    }

    private ApiException lockedAfterSales(java.util.List<String> fields) {
        return new ApiException("EVENT_LOCKED_AFTER_SALES",
                "Ce champ ne peut plus etre modifie apres la premiere vente",
                HttpStatus.CONFLICT, java.util.Map.of("fields", fields));
    }

    /**
     * Les champs qu'un partenaire ne peut plus toucher une fois la premiere vente
     * faite, et la capacite qui ne peut jamais descendre sous les quantites deja
     * mises en vente.
     */
    private void enforcePartnerLocks(Event event, EventUpdateRequest request, boolean privileged) {
        if (privileged || event.getOrganizerType() != OrganizerType.PARTNER || ticketSummaries == null) {
            return;
        }
        var summary = ticketSummaries.require(event.getId());
        java.util.List<String> refused = new java.util.ArrayList<>();
        if (summary.hasSales()) {
            if (request.getStartAt() != null && !request.getStartAt().equals(event.getStartAt())) {
                refused.add("startAt");
            }
            if (request.getEndAt() != null && !request.getEndAt().equals(event.getEndAt())) {
                refused.add("endAt");
            }
            if (request.getCapacity() != null && request.getCapacity() < summary.issuedCount()) {
                refused.add("capacity");
            }
            // Le lieu est aussi verrouille : un acheteur a paye pour une adresse.
            if (request.getPlaceId() != null && !request.getPlaceId().equals(event.getPlaceId())) {
                refused.add("placeId");
            }
            if (request.getProposedPlace() != null) {
                refused.add("proposedPlace");
            }
            if (changed(request.getLocationName(), event.getLocationName())) {
                refused.add("locationName");
            }
            if (changed(request.getLocationAddress(), event.getLocationAddress())) {
                refused.add("locationAddress");
            }
            if (request.getLocationLatitude() != null
                    && !request.getLocationLatitude().equals(event.getLocationLatitude())) {
                refused.add("locationLatitude");
            }
            if (request.getLocationLongitude() != null
                    && !request.getLocationLongitude().equals(event.getLocationLongitude())) {
                refused.add("locationLongitude");
            }
        }
        if (!refused.isEmpty()) {
            throw lockedAfterSales(java.util.List.copyOf(refused));
        }
        if (request.getCapacity() != null && request.getCapacity() < summary.totalQuantity()) {
            throw new ApiException("EVENT_CAPACITY_BELOW_TICKET_QUANTITIES",
                    "La capacite ne peut pas etre inferieure au total des billets mis en vente",
                    HttpStatus.CONFLICT, java.util.Map.of("totalQuantity", summary.totalQuantity()));
        }
    }

    private void validateCapacity(int capacity, int registeredCount) {
        if (capacity < registeredCount) {
            throw new ApiException(
                    "CAPACITY_TOO_LOW",
                    "La capacite ne peut pas etre inferieure au nombre d'inscrits",
                    HttpStatus.BAD_REQUEST
            );
        }
    }

    private void ensureModifiable(Event event) {
        if (event.getStatus() == EventStatus.CANCELLED || event.getStatus() == EventStatus.COMPLETED) {
            throw new ApiException(
                    "EVENT_NOT_MODIFIABLE",
                    "Un evenement annule ou termine ne peut pas etre modifie",
                    HttpStatus.CONFLICT
            );
        }
    }

    /**
     * L'inscription n'existe que pour une SORTIE (T2-C, decision de Daryl).
     *
     * <p>Un evenement fonctionne avec des billets : « Participer » et
     * « Se desinscrire » n'ont aucun sens pour lui, et les laisser ouverts
     * laisserait un contournement -- une requete directe suffisait a s'inscrire a
     * un evenement sans jamais prendre de billet. C'est le SERVEUR qui refuse,
     * pas seulement l'ecran.</p>
     *
     * <p>Les inscriptions deja enregistrees ne sont pas supprimees : elles restent
     * en base, comptees par {@code registered_count}, et ne donnent droit a aucun
     * billet. Seules de NOUVELLES inscriptions sont refusees.</p>
     */
    private void requireOuting(Event event) {
        if (event.activityKind() == com.yeyamo_mobile.api.event_service.enums.ActivityKind.EVENT) {
            throw new ApiException("USE_TICKETS",
                    "Cet evenement fonctionne avec des billets. Utilisez Obtenir un billet.",
                    HttpStatus.CONFLICT);
        }
    }

    private void ensureRegisterable(Event event) {
        if (event.getStatus() != EventStatus.PUBLISHED) {
            throw new ApiException("EVENT_NOT_PUBLISHED", "Seuls les evenements publies acceptent des inscriptions", HttpStatus.CONFLICT);
        }
        // T2-C 5.2 : une activite TERMINEE refuse toute nouvelle participation.
        // Lu avant « deja commencee » pour que la raison rendue soit la bonne :
        // une sortie finie n'est pas seulement commencee, elle est finie, et le
        // message de l'application en depend.
        if (event.isClosed()) {
            throw new ApiException("EVENT_CLOSED", "Cette activite est terminee", HttpStatus.CONFLICT,
                    java.util.Map.of("closedAt", String.valueOf(event.closedAt())));
        }
        if (!event.getStartAt().isAfter(Instant.now())) {
            throw new ApiException("EVENT_ALREADY_STARTED", "Impossible de s'inscrire a un evenement deja commence", HttpStatus.CONFLICT);
        }
        if (event.getRegisteredCount() >= event.getCapacity()) {
            throw new ApiException("EVENT_FULL", "La capacite maximale de l'evenement est atteinte", HttpStatus.CONFLICT);
        }
    }

    private void applySocialDistributionIntent(Event event, SocialDistributionRequest distribution) {
        boolean publishToFeed = distribution != null && distribution.publishToFeed();
        boolean publishToStory = distribution != null && distribution.publishToStory();
        event.setPublishToFeed(publishToFeed);
        event.setPublishToStory(publishToStory);
        event.setFeedDistributionStatus(publishToFeed
                ? SocialDistributionStatus.PENDING_MODERATION
                : SocialDistributionStatus.NOT_REQUESTED);
        event.setStoryDistributionStatus(publishToStory
                ? SocialDistributionStatus.PENDING_MODERATION
                : SocialDistributionStatus.NOT_REQUESTED);
        event.setFeedPostId(null);
        event.setStoryId(null);
        event.setFeedDistributionReason(null);
        event.setStoryDistributionReason(null);
    }

    private void updateSocialDistributionIntent(Event event, SocialDistributionRequest distribution) {
        // T2-C 1.3 : une seule lecture, qui accepte l'alias comme le statut canonique.
        if (!event.getStatus().isAwaitingReview()) {
            throw new ApiException(
                    "EVENT_SOCIAL_DISTRIBUTION_LOCKED",
                    "La diffusion sociale ne peut plus etre modifiee apres publication",
                    HttpStatus.CONFLICT);
        }
        applySocialDistributionIntent(event, distribution);
    }

    /**
     * Toute publication cree une publication, une seule fois (T2-C 7.1).
     *
     * <p><strong>Le defaut corrige.</strong> La diffusion sociale n'etait demandee
     * qu'a la CREATION, et seulement pour une sortie publique publiee d'emblee --
     * {@code immediatePublicOuting} (EventService:281). Un evenement de partenaire
     * nait DRAFT et se publie plus tard par sa propre route : ce chemin ne
     * demandait jamais rien, donc aucune publication n'etait creee. Les donnees de
     * production le disent exactement : deux sorties avec {@code feed_post_id}
     * renseigne, et l'evenement de partenaire en {@code NOT_REQUESTED}, sans
     * publication. C'est C7.</p>
     *
     * <p><strong>L'idempotence, par evenement.</strong> La demande n'est posee que
     * si rien n'a encore ete demande ET qu'aucune publication n'existe. Republier
     * un evenement depublie ne cree donc pas une seconde publication, et un rejeu
     * de cette methode n'a aucun effet.</p>
     */
    private void requestSocialDistributionOnce(Event event) {
        boolean alreadyPublished = event.getFeedPostId() != null || event.getStoryId() != null;
        boolean alreadyRequested = event.getFeedDistributionStatus() != SocialDistributionStatus.NOT_REQUESTED
                || event.getStoryDistributionStatus() != SocialDistributionStatus.NOT_REQUESTED;
        if (alreadyPublished || alreadyRequested) {
            return;
        }
        // Le fil seulement : une story disparait en 24 h, et un evenement a venir
        // doit rester visible. La sortie publique, elle, demande les deux depuis
        // toujours -- son comportement ne change pas.
        applySocialDistributionIntent(event, new SocialDistributionRequest(true, false));
        markSocialDistributionProcessing(event);
    }

    private void markSocialDistributionProcessing(Event event) {
        if (event.isPublishToFeed()
                && event.getFeedDistributionStatus() == SocialDistributionStatus.PENDING_MODERATION) {
            event.setFeedDistributionStatus(SocialDistributionStatus.PROCESSING);
        }
        if (event.isPublishToStory()
                && event.getStoryDistributionStatus() == SocialDistributionStatus.PENDING_MODERATION) {
            event.setStoryDistributionStatus(SocialDistributionStatus.PROCESSING);
        }
    }

    private void requireOwner(Event event, String actor, boolean privileged) {
        if (privileged) return;
        if (actor == null || event.getOwnerUserId() == null || !event.getOwnerUserId().equals(actor)) {
            throw new ApiException("EVENT_FORBIDDEN", "Cet evenement ne vous appartient pas", HttpStatus.FORBIDDEN);
        }
    }

    private boolean canAccess(Event event, String actor, boolean privileged) {
        if (event.getVisibility() == EventVisibility.PUBLIC || privileged) return true;
        if (actor == null) return false;
        if (actor.equals(event.getOwnerUserId())) return true;
        if (registrationRepository.existsByEventIdAndUserIdAndStatus(event.getId(), actor, RegistrationStatus.CONFIRMED)) return true;
        return invitations != null && invitations.existsByEventIdAndUserId(event.getId(), actor);
    }

    private void publishToParticipants(String type, Event event, String correlationId, String actor) {
        List<String> participants = registrationRepository.findUserIdsByEventIdAndStatus(event.getId(), RegistrationStatus.CONFIRMED)
                .stream().filter(userId -> !userId.equals(event.getOwnerUserId())).toList();
        eventPublisher.publishTargeted(type, event, participants, correlationId, actor, Map.of());
    }

    private List<String> recipients(String userId) {
        return userId == null || userId.isBlank() ? List.of() : List.of(userId);
    }

    private void validateStatusTransition(EventStatus current, EventStatus next) {
        validateStatusTransition(current, next, false);
    }

    /**
     * {@code partnerEvent} ouvre la seule transition nouvelle : un evenement de
     * partenaire va de {@code DRAFT} a {@code PUBLISHED} par sa route de publication,
     * et revient en brouillon tant qu'il n'a rien vendu. Les transitions des sorties
     * d'explorateurs ne changent pas.
     */
    private void validateStatusTransition(EventStatus current, EventStatus next, boolean partnerEvent) {
        if (partnerEvent && current == EventStatus.DRAFT && next == EventStatus.PUBLISHED) {
            return;
        }
        if (partnerEvent && current == EventStatus.PUBLISHED && next == EventStatus.DRAFT) {
            return;
        }
        boolean valid = switch (current) {
            case DRAFT -> next == EventStatus.PENDING_REVIEW || next == EventStatus.ARCHIVED;
            case PENDING, PENDING_REVIEW -> next == EventStatus.PUBLISHED || next == EventStatus.CANCELLED
                    || next == EventStatus.REJECTED || next == EventStatus.ARCHIVED;
            case PUBLISHED -> next == EventStatus.CANCELLED || next == EventStatus.COMPLETED;
            case SUSPENDED -> next == EventStatus.PUBLISHED || next == EventStatus.ARCHIVED;
            case REJECTED -> next == EventStatus.DRAFT || next == EventStatus.ARCHIVED;
            case ARCHIVED, CANCELLED, COMPLETED -> false;
        };

        if (!valid) {
            throw new ApiException(
                    "INVALID_STATUS_TRANSITION",
                    "Transition de statut non autorisee de " + current + " vers " + next,
                    HttpStatus.BAD_REQUEST
            );
        }
    }

    private GeographicFields geography(EventRequest request) {
        if (request.getCountryCode() == null || request.getCountryCode().isBlank()) return null;
        GeographicFields geography = new GeographicFields(request.getCountryCode());
        geography.setLocation(request.getAdminLevel1Id(), request.getAdminLevel2Id(), request.getCityId(), request.getLocalityId());
        geography.setCoordinates(request.getLatitude(), request.getLongitude());
        geography.setLanguageCode(request.getLanguageCode());
        return geography;
    }

    private void validateCountryFeatures(EventRequest request, GeographicFields geography) {
        if (geography == null) {
            if (countries != null) throw new ApiException("COUNTRY_REQUIRED", "Un pays est requis pour créer un événement", HttpStatus.BAD_REQUEST);
            return;
        }
        if (countries == null) return;
        try {
            countries.validateFeature(geography.getCountryCode(), CountryFeature.CONTENT_PUBLISHING);
            countries.validateFeature(geography.getCountryCode(), CountryFeature.EVENT_FEATURE);
            countries.validateCity(geography.getCountryCode(), geography.getCityId());
        } catch (CountryConfigClient.CountryConfigException exception) {
            throw new ApiException("COUNTRY_CONFIGURATION_REJECTED", exception.getMessage(), HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * Le lieu canonique d'une sortie d'explorateur est verifie dans le modele de
     * lecture local.
     *
     * <p>Un evenement de partenaire ne passe pas par la : son lieu est verifie chez
     * place-service ({@link #copyFromPublishedPlace}), qui est la source de verite.
     * Le modele de lecture local est alimente par projection, donc un lieu tout juste
     * valide n'y est pas encore ; l'exiger refuserait un lieu pourtant publie.</p>
     */
    private void validatePlace(EventRequest request, boolean partnerEvent) {
        if (partnerEvent || request.isVirtual() || request.getPlaceId() == null || places == null) {
            return;
        }
        PlaceReadModel place = places.findById(request.getPlaceId())
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
        if (!place.isActive()) {
            throw new ApiException("PLACE_NOT_ACTIVE", "Le lieu selectionne n'est pas actif", HttpStatus.BAD_REQUEST);
        }
    }

    private void validateLocation(EventRequest request, boolean partnerEvent) {
        if (request.isVirtual()) return;
        if (request.getProposedPlace() != null) {
            // Le lieu propose porte lui-meme nom, adresse et coordonnees, verifies par
            // les annotations de ProposedPlaceRequest ; il est recopie sur l'evenement.
            return;
        }
        if (request.getPlaceId() != null) {
            if (partnerEvent) {
                // Pour un partenaire, le lieu publie fait foi : ce que le telephone a
                // envoye comme adresse est remplace, pas refuse.
                return;
            }
            if (request.getLocationName() != null || request.getLocationAddress() != null
                    || request.getLocationLatitude() != null || request.getLocationLongitude() != null
                    || request.getLocationPlaceId() != null) {
                throw new ApiException("EVENT_LOCATION_AMBIGUOUS", "Choisissez un lieu canonique ou une localisation libre", HttpStatus.BAD_REQUEST);
            }
            return;
        }
        if (blankToNull(request.getLocationName()) == null || blankToNull(request.getLocationAddress()) == null
                || request.getLocationLatitude() == null || request.getLocationLongitude() == null) {
            throw new ApiException("EVENT_LOCATION_REQUIRED", "Un lieu canonique ou une localisation libre complete est requis", HttpStatus.BAD_REQUEST);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
