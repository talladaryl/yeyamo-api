package com.yeyamo_mobile.api.place_service.proposal;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PlaceCategoryRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Reçoit les lieux proposés par les partenaires depuis leurs événements.
 *
 * <p>Trois issues, dans cet ordre :</p>
 * <ol>
 *   <li>le lieu existe déjà, <strong>publié</strong>, au même nom et à moins de 100 m :
 *       l'événement y est rattaché, rien n'est créé ({@code place.proposal_matched}) ;</li>
 *   <li>une proposition identique est déjà en attente : elle est <strong>réutilisée</strong>,
 *       et le nouvel événement s'y rattache — deux partenaires qui signalent le même
 *       bar ne doivent pas créer deux lieux à valider ;</li>
 *   <li>sinon, le lieu est créé en {@code PENDING}, non revendiqué, et une demande de
 *       validation est publiée ({@code place.validation_requested}).</li>
 * </ol>
 *
 * <p>L'idempotence tient à la clé primaire de {@link PlaceEventProposal} : un événement
 * rejoué est reconnu et ignoré.</p>
 */
@Component
public class EventPlaceProposalConsumer {
    private static final Logger log = LoggerFactory.getLogger(EventPlaceProposalConsumer.class);

    private final ObjectMapper mapper;
    private final PlaceRepository places;
    private final PlaceEventProposalRepository proposals;
    private final PlaceProposalPublisher publisher;
    private final PlaceLocationResolver locations;
    private final PlaceCategoryRepository categories;

    public EventPlaceProposalConsumer(ObjectMapper mapper, PlaceRepository places,
            PlaceEventProposalRepository proposals, PlaceProposalPublisher publisher,
            PlaceLocationResolver locations, PlaceCategoryRepository categories) {
        this.mapper = mapper;
        this.places = places;
        this.proposals = proposals;
        this.publisher = publisher;
        this.locations = locations;
        this.categories = categories;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.event-events:event.events}",
            groupId = "${spring.kafka.consumer.group-id:place-service}-place-proposals")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode envelope = mapper.readTree(raw);
        if (!"event.place_proposed".equals(text(envelope, "eventType"))) {
            return;
        }
        JsonNode payload = envelope.path("payload");
        Proposal proposal = Proposal.from(payload);
        if (proposal == null) {
            log.warn("event=PLACE_PROPOSAL_INCOMPLETE eventId={}", text(payload, "eventId"));
            return;
        }
        if (proposals.existsById(proposal.eventId())) {
            // Evenement rejoue : la proposition a deja ete traitee.
            return;
        }

        Place published = firstMatch(proposal, true);
        if (published != null) {
            proposals.save(new PlaceEventProposal(proposal.eventId(), published.getId(), proposal.partnerId(), true));
            publisher.matched(proposal.eventId(), published.getId());
            log.info("event=PLACE_PROPOSAL_MATCHED eventId={} placeId={}", proposal.eventId(), published.getId());
            return;
        }

        Place pending = firstMatch(proposal, false);
        if (pending != null) {
            proposals.save(new PlaceEventProposal(proposal.eventId(), pending.getId(), proposal.partnerId(), false));
            publisher.validationRequested(pending, eventIds(pending.getId(), proposal.eventId()));
            log.info("event=PLACE_PROPOSAL_REUSED eventId={} placeId={}", proposal.eventId(), pending.getId());
            return;
        }

        Place created = create(proposal);
        if (created == null) {
            // Aucune ville connue dans ce pays : plutot que d'ecrire un lieu incomplet
            // (region et ville sont NOT NULL), la proposition est relachee. L'evenement
            // garde son adresse et cesse d'attendre.
            log.warn("event=PLACE_PROPOSAL_NO_CITY eventId={} countryCode={}",
                    proposal.eventId(), proposal.countryCode());
            publisher.unplaceable(proposal.eventId());
            return;
        }
        proposals.save(new PlaceEventProposal(proposal.eventId(), created.getId(), proposal.partnerId(), false));
        publisher.validationRequested(created, List.of(proposal.eventId()));
        log.info("event=PLACE_PROPOSAL_CREATED eventId={} placeId={} cityId={}",
                proposal.eventId(), created.getId(), created.getCity().getId());
    }

    /**
     * Le premier lieu de même nom à moins de 100 m, publié ou en attente selon
     * {@code publishedOnly}.
     */
    private Place firstMatch(Proposal proposal, boolean publishedOnly) {
        List<Place> candidates = places.findNearbyDuplicateCandidates(proposal.latitude(), proposal.longitude(),
                PlaceMatching.MATCH_RADIUS_METRES);
        return candidates.stream()
                .filter(place -> publishedOnly
                        ? place.getStatus() == PlaceStatus.PUBLISHED
                        : place.getStatus() == PlaceStatus.PENDING)
                .filter(place -> place.getLatitude() != null && place.getLongitude() != null)
                .filter(place -> PlaceMatching.samePlace(proposal.name(), proposal.latitude(), proposal.longitude(),
                        place.getName(), place.getLatitude(), place.getLongitude()))
                .findFirst()
                .orElse(null);
    }

    /** Le lieu cree, ou {@code null} si aucune ville ne peut le porter. */
    private Place create(Proposal proposal) {
        City city = locations.resolve(proposal.countryCode(), proposal.city(),
                proposal.latitude(), proposal.longitude()).orElse(null);
        if (city == null) {
            return null;
        }
        Place place = new Place();
        place.setId(UUID.randomUUID());
        // Region et ville sont obligatoires en base : elles sont deduites du point et
        // du nom de ville saisis, jamais demandees au client.
        place.setCity(city);
        place.setRegion(city.getRegion());
        category(proposal.categoryId()).ifPresent(place::setCategory);
        place.setName(proposal.name());
        place.setSlug(uniqueSlug(proposal.name()));
        place.setAddress(proposal.address());
        place.setLatitude(proposal.latitude());
        place.setLongitude(proposal.longitude());
        place.setCountryCode(proposal.countryCode());
        // En attente de validation : invisible des listes et de la carte publiques,
        // qui filtrent toutes sur PUBLISHED.
        place.setStatus(PlaceStatus.PENDING);
        place.setProposedByPartnerId(proposal.partnerId());
        place.setClaimed(false);
        place.setSource("PARTNER_EVENT");
        place.setVerified(false);
        return places.save(place);
    }

    /**
     * La categorie choisie par le partenaire, si elle existe encore. Les categories
     * de lieu sont identifiees par un entier ({@code PlaceCategory#id}) ; la
     * proposition la transporte en texte, parce que {@code ProposedPlaceRequest} la
     * declare ainsi.
     */
    private java.util.Optional<com.yeyamo_mobile.api.place_service.models.PlaceCategory> category(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            return categories.findById(Long.valueOf(rawId.trim()));
        } catch (NumberFormatException notANumber) {
            return java.util.Optional.empty();
        }
    }

    private String uniqueSlug(String name) {
        String base = PlaceMatching.normalise(name).replace(' ', '-');
        if (base.isEmpty()) {
            base = "lieu";
        }
        String candidate = base;
        int suffix = 2;
        while (places.existsBySlug(candidate)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    private List<String> eventIds(UUID placeId, String newEventId) {
        List<String> ids = new java.util.ArrayList<>(
                proposals.findByPlaceId(placeId).stream().map(PlaceEventProposal::getEventId).toList());
        if (!ids.contains(newEventId)) {
            ids.add(newEventId);
        }
        return List.copyOf(ids);
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    /** Ce qu'un événement doit porter pour qu'une proposition soit exploitable. */
    record Proposal(String eventId, UUID partnerId, String name, String address, String city, String countryCode,
            String categoryId, double latitude, double longitude) {

        static Proposal from(JsonNode payload) {
            String eventId = asText(payload, "eventId");
            String name = asText(payload, "name");
            if (eventId == null || name == null || name.isBlank()
                    || !payload.hasNonNull("latitude") || !payload.hasNonNull("longitude")) {
                return null;
            }
            String partner = asText(payload, "partnerId");
            return new Proposal(eventId, partner == null ? null : UUID.fromString(partner), name,
                    asText(payload, "address"), asText(payload, "city"), asText(payload, "countryCode"),
                    asText(payload, "categoryId"),
                    payload.get("latitude").asDouble(), payload.get("longitude").asDouble());
        }

        private static String asText(JsonNode node, String field) {
            JsonNode value = node.get(field);
            return value == null || value.isNull() ? null : value.asText();
        }
    }
}
