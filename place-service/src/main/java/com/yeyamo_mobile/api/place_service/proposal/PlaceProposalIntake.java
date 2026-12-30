package com.yeyamo_mobile.api.place_service.proposal;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.PlaceCategory;
import com.yeyamo_mobile.api.place_service.repository.PlaceCategoryRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Ce qu'on fait d'un lieu signalé, quel que soit le sujet qui l'a signalé.
 *
 * <p>Trois issues, dans cet ordre :</p>
 * <ol>
 *   <li>le lieu existe déjà, <strong>publié</strong>, au même nom et à moins de 100 m :
 *       le sujet y est rattaché, rien n'est créé ({@code place.proposal_matched}) ;</li>
 *   <li>une proposition identique est déjà en attente : elle est
 *       <strong>réutilisée</strong> — un événement et une offre au même endroit ne
 *       doivent pas créer deux lieux à valider ;</li>
 *   <li>sinon, le lieu est créé en {@code PENDING}, non revendiqué, et une demande de
 *       validation est publiée ({@code place.validation_requested}).</li>
 * </ol>
 *
 * <p>Cette classe est née du palier 1 de P5 : la même logique servait déjà aux
 * événements, et une offre réservable signale un lieu de la même façon. Elle est donc
 * <strong>extraite</strong> du consommateur d'événements plutôt que recopiée.</p>
 */
@Service
public class PlaceProposalIntake {
    private static final Logger log = LoggerFactory.getLogger(PlaceProposalIntake.class);

    private final PlaceRepository places;
    private final PlaceEventProposalRepository proposals;
    private final PlaceProposalPublisher publisher;
    private final PlaceLocationResolver locations;
    private final PlaceCategoryRepository categories;

    public PlaceProposalIntake(PlaceRepository places, PlaceEventProposalRepository proposals,
            PlaceProposalPublisher publisher, PlaceLocationResolver locations, PlaceCategoryRepository categories) {
        this.places = places;
        this.proposals = proposals;
        this.publisher = publisher;
        this.locations = locations;
        this.categories = categories;
    }

    /** Traite une proposition. Un sujet rejoué ne produit rien. */
    public void accept(Proposal proposal) {
        if (proposals.existsById(new PlaceEventProposal.Key(proposal.subjectType(), proposal.subjectId()))) {
            // Sujet rejoue : la proposition a deja ete traitee.
            return;
        }

        Place published = firstMatch(proposal, true);
        if (published != null) {
            proposals.save(new PlaceEventProposal(proposal.subjectType(), proposal.subjectId(), published.getId(),
                    proposal.partnerId(), true));
            publisher.matched(proposal.subjectType(), proposal.subjectId(), published.getId());
            log.info("event=PLACE_PROPOSAL_MATCHED subjectType={} subjectId={} placeId={}",
                    proposal.subjectType(), proposal.subjectId(), published.getId());
            return;
        }

        Place pending = firstMatch(proposal, false);
        if (pending != null) {
            proposals.save(new PlaceEventProposal(proposal.subjectType(), proposal.subjectId(), pending.getId(),
                    proposal.partnerId(), false));
            publisher.validationRequested(pending, subjects(pending.getId(), proposal));
            log.info("event=PLACE_PROPOSAL_REUSED subjectType={} subjectId={} placeId={}",
                    proposal.subjectType(), proposal.subjectId(), pending.getId());
            return;
        }

        Place created = create(proposal);
        if (created == null) {
            // Aucune ville connue dans ce pays : plutot que d'ecrire un lieu incomplet
            // (region et ville sont NOT NULL), la proposition est relachee. Le sujet
            // garde son adresse et cesse d'attendre.
            log.warn("event=PLACE_PROPOSAL_NO_CITY subjectType={} subjectId={} countryCode={}",
                    proposal.subjectType(), proposal.subjectId(), proposal.countryCode());
            publisher.unplaceable(proposal.subjectType(), proposal.subjectId());
            return;
        }
        proposals.save(new PlaceEventProposal(proposal.subjectType(), proposal.subjectId(), created.getId(),
                proposal.partnerId(), false));
        publisher.validationRequested(created,
                List.of(new PlaceProposalPublisher.Subject(proposal.subjectType(), proposal.subjectId())));
        log.info("event=PLACE_PROPOSAL_CREATED subjectType={} subjectId={} placeId={} cityId={}",
                proposal.subjectType(), proposal.subjectId(), created.getId(), created.getCity().getId());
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

    /** Le lieu créé, ou {@code null} si aucune ville ne peut le porter. */
    private Place create(Proposal proposal) {
        City city = locations.resolve(proposal.countryCode(), proposal.city(),
                proposal.latitude(), proposal.longitude()).orElse(null);
        if (city == null) {
            return null;
        }
        Place place = new Place();
        /*
         * G0.1. L'identifiant est pose ici, et il DOIT l'etre : la colonne
         * `places.id` n'a pas de valeur par defaut en base. Ce qui etait faux,
         * c'etait l'annotation `@GeneratedValue` de `Place`, retiree avec le
         * drapeau `Persistable` qui dit a Spring Data que l'entite est neuve.
         */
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
        place.setSource(proposal.source());
        place.setVerified(false);
        return places.save(place);
    }

    /**
     * La catégorie choisie par le partenaire, si elle existe encore. Les catégories de
     * lieu sont identifiées par un entier ; la proposition la transporte en texte,
     * parce que les deux DTO d'origine la déclarent ainsi.
     */
    private Optional<PlaceCategory> category(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return Optional.empty();
        }
        try {
            return categories.findById(Long.valueOf(rawId.trim()));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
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

    /** Tous les sujets d'un lieu réutilisé, le nouveau compris. */
    private List<PlaceProposalPublisher.Subject> subjects(UUID placeId, Proposal proposal) {
        List<PlaceProposalPublisher.Subject> subjects =
                new ArrayList<>(PlaceProposalPublisher.Subject.of(proposals.findByPlaceId(placeId)));
        PlaceProposalPublisher.Subject incoming =
                new PlaceProposalPublisher.Subject(proposal.subjectType(), proposal.subjectId());
        if (!subjects.contains(incoming)) {
            subjects.add(incoming);
        }
        return List.copyOf(subjects);
    }

    /**
     * Ce qu'un sujet doit porter pour qu'une proposition soit exploitable.
     *
     * <p>{@code source} distingue l'origine sur le lieu créé : {@code PARTNER_EVENT} ou
     * {@code PARTNER_OFFER}. La colonne {@code places.source} accepte ces valeurs par
     * sa contrainte.</p>
     */
    public record Proposal(String subjectType, String subjectId, String source, UUID partnerId, String name,
            String address, String city, String countryCode, String categoryId, double latitude, double longitude) {

        /** Lit la charge utile commune aux deux sujets. */
        public static Proposal from(JsonNode payload, String subjectType, String idField, String source) {
            String subjectId = asText(payload, idField);
            String name = asText(payload, "name");
            if (subjectId == null || name == null || name.isBlank()
                    || !payload.hasNonNull("latitude") || !payload.hasNonNull("longitude")) {
                return null;
            }
            String partner = asText(payload, "partnerId");
            return new Proposal(subjectType, subjectId, source,
                    partner == null ? null : UUID.fromString(partner), name,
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
