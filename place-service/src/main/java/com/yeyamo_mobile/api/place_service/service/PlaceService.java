package com.yeyamo_mobile.api.place_service.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.dto.PlaceResponse;
import com.yeyamo_mobile.api.place_service.dto.PlaceCardProjection;
import com.yeyamo_mobile.api.place_service.dto.PlaceSummaryResponse;
import com.yeyamo_mobile.api.place_service.proposal.PlaceMatching;
import com.yeyamo_mobile.api.place_service.dto.AdminPlaceResponse;
import com.yeyamo_mobile.api.place_service.dto.PartnerPlaceResponse;
import com.yeyamo_mobile.api.place_service.dto.PlaceStatusRequest;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.enums.MediaType;
import com.yeyamo_mobile.api.place_service.event.PlaceEventPublisher;
import com.yeyamo_mobile.api.place_service.client.MediaOwnershipClient;
import com.yeyamo_mobile.api.place_service.exception.ApiException;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.District;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.PlaceCategory;
import com.yeyamo_mobile.api.place_service.models.PlaceMedia;
import com.yeyamo_mobile.api.place_service.models.PlaceSchedule;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;
import com.yeyamo_mobile.api.place_service.util.SlugUtil;

@Service
@Transactional
public class PlaceService {

    /**
     * F0.2. Ce service n'avait aucun journal : la chronologie du 28/12 a du etre
     * reconstituee depuis la passerelle et PostgreSQL, sans rien de place-service
     * entre les deux. Les deux evenements qui comptent -- un rejeu reconnu, une
     * course gagnee par l'autre -- sont desormais traces. Aucune donnee
     * personnelle : un identifiant de partenaire et un identifiant de lieu.
     */
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(PlaceService.class);

    private static final int DEFAULT_NEARBY_LIMIT = 50;

    private final PlaceRepository placeRepository;
    private final RegionService regionService;
    private final CityService cityService;
    private final DistrictService districtService;
    private final CategoryService categoryService;
    private final PlaceEventPublisher eventPublisher;
    private final PartnerReadModelRepository partners;

    public PlaceService(
            PlaceRepository placeRepository,
            RegionService regionService,
            CityService cityService,
            DistrictService districtService,
            CategoryService categoryService,
            PlaceEventPublisher eventPublisher
    ) {
        this(placeRepository, regionService, cityService, districtService, categoryService, eventPublisher, null);
    }

    @Autowired
    public PlaceService(
            PlaceRepository placeRepository,
            RegionService regionService,
            CityService cityService,
            DistrictService districtService,
            CategoryService categoryService,
            PlaceEventPublisher eventPublisher,
            PartnerReadModelRepository partners
    ) {
        this.placeRepository = placeRepository;
        this.regionService = regionService;
        this.cityService = cityService;
        this.districtService = districtService;
        this.categoryService = categoryService;
        this.eventPublisher = eventPublisher;
        this.partners = partners;
    }

    @Transactional(readOnly = true)
    public PlaceResponse getById(UUID id) {
        Place place = placeRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
        return PlaceResponse.from(place);
    }

    @Transactional(readOnly = true)
    public List<PlaceSummaryResponse> findByRegionSlug(String slug) {
        regionService.getEntityBySlug(slug);
        return placeRepository.findByRegionSlug(slug, PlaceStatus.PUBLISHED).stream()
                .map(PlaceSummaryResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PlaceSummaryResponse> findByCityId(UUID cityId) {
        cityService.getEntityById(cityId);
        /*
         * F1.4. Ce chemin est le REPLI de « Pres de vous » quand la position est
         * refusee ou indisponible : il doit porter la couverture et la ville pour
         * les memes raisons, sans quoi la section change d'apparence selon que la
         * localisation est accordee ou non.
         */
        List<Place> places = placeRepository.findByCityId(cityId, PlaceStatus.PUBLISHED);
        Map<UUID, PlaceCardProjection> cards = cardFields(places);
        return places.stream()
                .map(place -> summaryWithCard(place, null, cards))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PlaceSummaryResponse> findNearby(
            double latitude,
            double longitude,
            double radiusKm,
            Long categoryId,
            Integer limit
    ) {
        int effectiveLimit = limit == null || limit <= 0 ? DEFAULT_NEARBY_LIMIT : Math.min(limit, 100);
        double radiusMeters = radiusKm * 1000;
        List<Place> places = placeRepository.findNearby(latitude, longitude, radiusMeters, categoryId, effectiveLimit);
        Map<UUID, PlaceCardProjection> cards = cardFields(places);
        return places.stream()
                .map(place -> summaryWithCard(place, distanceKm(latitude, longitude, place), cards))
                .toList();
    }

    /**
     * La ville et la couverture de ces lieux, en UNE requete (F1.4).
     *
     * <p>Une liste vide ne declenche aucune requete : {@code IN ()} est invalide
     * en SQL, et il n'y a de toute facon rien a decorer.</p>
     *
     * <p>Les colonnes sont lues par position, dans l'ordre du {@code SELECT} de
     * {@code findCardFieldsByIds}. Le pilote rend un {@code UUID} pour une
     * colonne {@code uuid} et une {@code String} pour un {@code varchar} ; tout
     * autre type est traite comme absent plutot que de faire echouer la liste
     * entiere -- une carte sans couverture reste une carte.</p>
     */
    private Map<UUID, PlaceCardProjection> cardFields(List<Place> places) {
        if (places == null || places.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = places.stream().map(Place::getId).filter(java.util.Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, PlaceCardProjection> byId = new java.util.HashMap<>();
        for (Object[] row : placeRepository.findCardFieldsByIds(ids)) {
            if (row == null || row.length < 3 || !(row[0] instanceof UUID placeId)) {
                continue;
            }
            String cityName = row[1] instanceof String name ? name : null;
            UUID coverMediaId = row[2] instanceof UUID media ? media : null;
            byId.put(placeId, new PlaceCardProjection(placeId, cityName, coverMediaId));
        }
        return byId;
    }

    /** Le resume d'un lieu, decore de sa ville et de sa couverture quand on les a. */
    private PlaceSummaryResponse summaryWithCard(Place place, Double distanceKm,
            Map<UUID, PlaceCardProjection> cards) {
        PlaceCardProjection card = cards.get(place.getId());
        return PlaceSummaryResponse.from(place, distanceKm,
                card == null ? null : card.cityName(),
                card == null ? null : card.coverMediaId());
    }

    /**
     * La distance en kilometres entre le point demande et un lieu (T2-B 5.1).
     *
     * <p>La requete de proximite trie deja par {@code ST_Distance} mais ne
     * ramene pas la valeur ; on la recalcule ici avec la meme formule de
     * Haversine que {@link PlaceMatching}, sur les memes coordonnees. Arrondi au
     * dixieme de kilometre : c'est la precision que l'affichage utilise, et cela
     * evite de publier une position au metre pres.</p>
     *
     * <p>Aucune coordonnee n'est journalisee ici, ni la position demandee ni
     * celle du lieu.</p>
     */
    private Double distanceKm(double latitude, double longitude, Place place) {
        if (place.getLatitude() == null || place.getLongitude() == null) {
            return null;
        }
        double metres = PlaceMatching.distanceMetres(latitude, longitude,
                place.getLatitude(), place.getLongitude());
        return Math.round(metres / 100.0) / 10.0;
    }

    @Transactional(readOnly = true)
    public Page<PlaceSummaryResponse> listPublished(Long categoryId, Long regionId, UUID cityId, Pageable pageable) {
        Specification<Place> specification = (root, query, cb) -> cb.equal(root.get("status"), PlaceStatus.PUBLISHED);
        if (categoryId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("category").get("id"), categoryId));
        if (regionId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("region").get("id"), regionId));
        if (cityId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("city").get("id"), cityId));
        Pageable bounded = PageRequest.of(Math.max(0, pageable.getPageNumber()), Math.min(50, Math.max(1, pageable.getPageSize())),
                pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(Sort.Direction.ASC, "name"));
        return placeRepository.findAll(specification, bounded).map(PlaceSummaryResponse::from);
    }

    /**
     * Le nombre maximal de photos d'un lieu (P2 a).
     *
     * <p>Une couverture et quatre autres : c'est ce que l'etape « Photos » promet,
     * et la borne doit vivre cote SERVEUR -- un client peut toujours envoyer
     * davantage.</p>
     */
    static final int MAX_PLACE_MEDIA = 5;

    /**
     * AP 1.2. La verification de propriete d'un media.
     *
     * <p>Injectee par mutateur et {@code required = false} : plusieurs tests
     * construisent ce service positionnellement, et un parametre de plus les
     * casserait. Absente, aucun rattachement n'est verifie -- c'est le
     * comportement d'avant, et les tests qui ne l'injectent pas ne parlent pas de
     * cette regle.</p>
     */
    private MediaOwnershipClient mediaOwnership;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMediaOwnership(MediaOwnershipClient value) {
        this.mediaOwnership = value;
    }


    public PlaceResponse create(PlaceRequest request) {
        return create(request, null);
    }

    public PlaceResponse create(PlaceRequest request, String actorId) {
        return create(request, actorId, null);
    }

    /**
     * Cree un lieu, une seule fois par cle de tentative (F0.2).
     *
     * <p><strong>Ce que la production a montre.</strong> Le 28/12, le lieu
     * « Falaise A » a ete cree a 12:03:50 ; la personne a vu « Creation
     * impossible » quatre fois -- un 503 de la passerelle, un 500, puis trois
     * {@code PLACE_SLUG_EXISTS}. Le lieu existait depuis le premier appel.</p>
     *
     * <p><strong>Les trois portes, dans cet ordre.</strong></p>
     * <ol>
     *   <li>La cle de tentative est lue AVANT toute ecriture : un second envoi
     *       rend le lieu deja cree, jamais un doublon.</li>
     *   <li>Le slug prend un suffixe deterministe au lieu de refuser -- un
     *       partenaire ne doit jamais etre bloque parce qu'un autre lieu porte un
     *       nom voisin.</li>
     *   <li>Une violation d'unicite CONCURRENTE -- deux envois qui passent la
     *       premiere porte ensemble -- est rattrapee et devient la meme reponse
     *       idempotente, jamais un 500.</li>
     * </ol>
     */
    public PlaceResponse create(PlaceRequest request, String actorId, String idempotencyKey) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim();

        /*
         * Porte 1 : la cle de tentative, avant toute ecriture.
         *
         * <p>Volontairement AVANT les controles de partenaire et de media : un
         * rejeu n'a pas a repayer dix-neuf secondes d'appels internes pour
         * s'entendre dire ce qu'il sait deja.</p>
         */
        if (key != null && request.getPartnerId() != null) {
            PlaceResponse existing = findByIdempotencyKey(request.getPartnerId(), key);
            if (existing != null) {
                log.info("event=PLACE_CREATE_REPLAYED partnerId={} placeId={}",
                        request.getPartnerId(), existing.id());
                return existing;
            }
        }
        if (actorId != null) {
            if (partners == null) {
                throw new ApiException("PARTNER_VALIDATION_UNAVAILABLE", "Validation partenaire indisponible", HttpStatus.SERVICE_UNAVAILABLE);
            }
            PartnerReadModel partner = partners.findById(request.getPartnerId())
                    .orElseThrow(() -> new ApiException("PARTNER_NOT_FOUND", "Partenaire introuvable", HttpStatus.NOT_FOUND));
            if (!partner.getOwnerUserId().equals(actorId)) {
                throw new ApiException("PARTNER_FORBIDDEN", "Ce partenaire ne vous appartient pas", HttpStatus.FORBIDDEN);
            }
            if (!partner.isApproved()) {
                throw new ApiException("PARTNER_NOT_APPROVED", "Le partenaire doit etre approuve avant de creer un lieu", HttpStatus.CONFLICT);
            }
        }
        Place place = new Place();
        applyRequest(place, request, actorId);
        if (actorId != null) {
            /*
             * T2-B 1.2. Un etablissement cree par un partenaire APPROUVE est PUBLIE,
             * et c'est le SERVEUR qui le decide.
             *
             * <p><strong>Le defaut corrige.</strong> L'application envoyait
             * {@code status: 'DRAFT'} en dur, et le type qu'elle expose
             * n'autorisait meme pas {@code PUBLISHED}. Le lieu restait donc
             * brouillon : invisible des listes publiques, qui filtrent toutes sur
             * {@code PUBLISHED} ; jamais recopie en document de decouverte, parce
             * que l'indexeur n'active que ce qui est publie ; et absent de la file
             * de validation de la console, qui regarde {@code PENDING}. D'ou
             * « enregistre en brouillon, en attente de validation » suivi de rien
             * du tout, nulle part.</p>
             *
             * <p>Le statut demande par le client est IGNORE sur ce chemin : un
             * partenaire approuve n'a pas a demander la permission de publier chez
             * lui, et un client ne doit pas pouvoir decider de la visibilite d'un
             * contenu. Les trois controles qui precedent -- le partenaire existe,
             * il vous appartient, il est approuve -- restent la seule porte.</p>
             *
             * <p>La route d'administration, elle, continue d'honorer le statut
             * demande : c'est {@code create(request)} sans acteur.</p>
             */
            /*
             * P2 a. Un etablissement PUBLIE a une couverture.
             *
             * <p>Le controle est ici, et pas seulement a l'ecran : l'ecran
             * desactive « Publier », mais un client peut toujours appeler la route
             * directement. Un lieu publie sans photo retombe sur le visuel de sa
             * categorie dans Explorer -- acceptable pour les six lieux deja en
             * ligne, pas pour un nouveau.</p>
             *
             * <p>La route d'administration ({@code create(request)}, sans acteur)
             * n'est pas concernee : elle importe des lieux de reference, qui n'ont
             * pas de partenaire pour les photographier.</p>
             */
            if (request.getMedia() == null || request.getMedia().isEmpty()) {
                throw new ApiException("PLACE_COVER_REQUIRED", "Ajoutez une photo de couverture",
                        HttpStatus.BAD_REQUEST);
            }
            place.setStatus(PlaceStatus.PUBLISHED);
            place.setClaimed(true);
        }
        /*
         * Porte 2 : le slug est RENDU unique, il n'est plus refuse.
         *
         * <p><strong>Le defaut.</strong> {@code existsBySlug} puis 409
         * {@code PLACE_SLUG_EXISTS}. Deux consequences, toutes deux vues le 28/12 :
         * un partenaire dont le lieu se normalise comme un lieu existant etait
         * BLOQUE -- il ne pouvait rien y faire, le slug n'est pas un champ de
         * l'ecran --, et un rejeu de sa propre creation reussie recevait ce meme
         * 409, que le mobile traduisait « Cette action n'est pas disponible ».</p>
         *
         * <p>Le suffixe est le meme motif que {@code CatalogAssetService:176} : les
         * huit premiers caracteres de l'identifiant du lieu. DETERMINISTE, donc un
         * rejeu produit le meme slug -- ce qui est exactement ce qu'il faut pour
         * que la porte 3 reconnaisse un doublon.</p>
         */
        UUID placeId = place.getId() == null ? UUID.randomUUID() : place.getId();
        place.setId(placeId);
        String slug = uniqueSlug(resolveSlug(request.getSlug(), request.getName()), placeId);
        place.setSlug(slug);
        place.setIdempotencyKey(key);

        /*
         * Porte 3 : la violation d'unicite concurrente.
         *
         * <p>C'est le 500 de 12:03:56, concurrent de la fin du premier appel. Deux
         * envois peuvent passer la porte 1 ensemble -- elle LIT, elle ne verrouille
         * pas -- et c'est alors l'index unique qui tranche, au `flush`. Le perdant
         * ne doit pas rendre 500 : il doit rendre ce que le gagnant a cree.</p>
         *
         * <p>Le `flush` est explicite : sans lui, la violation surviendrait a la
         * fermeture de la transaction, hors de ce bloc, et remonterait en 500.</p>
         */
        Place saved;
        try {
            saved = placeRepository.saveAndFlush(place);
        } catch (org.springframework.dao.DataIntegrityViolationException concurrent) {
            PlaceResponse winner = key == null || request.getPartnerId() == null ? null
                    : findByIdempotencyKey(request.getPartnerId(), key);
            if (winner != null) {
                log.info("event=PLACE_CREATE_RACE_RESOLVED partnerId={} placeId={}",
                        request.getPartnerId(), winner.id());
                return winner;
            }
            // Sans cle de tentative, on ne peut pas savoir lequel est le notre :
            // le refus reste, mais avec un code que le mobile sait traduire.
            throw new ApiException("PLACE_ALREADY_EXISTS",
                    "Ce lieu vient d'etre cree. Ouvrez vos lieux pour le retrouver.",
                    HttpStatus.CONFLICT);
        }
        eventPublisher.publishCreated(saved);
        return PlaceResponse.from(placeRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    /**
     * Le lieu deja cree sous cette cle, ou {@code null}.
     *
     * <p>Lecture seule, reservee au partenaire qui porte la cle : la recherche est
     * faite sur {@code (partner_id, idempotency_key)}, donc une cle devinee ne rend
     * rien sans le bon partenaire.</p>
     */
    @Transactional(readOnly = true)
    public PlaceResponse findByIdempotencyKey(UUID partnerId, String idempotencyKey) {
        if (partnerId == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        return placeRepository.findByPartnerIdAndIdempotencyKey(partnerId, idempotencyKey.trim())
                .map(place -> PlaceResponse.from(
                        placeRepository.findDetailedById(place.getId()).orElse(place)))
                .orElse(null);
    }

    /**
     * La meme lecture, mais en verifiant que le partenaire appartient a l'appelant
     * (F0.2).
     *
     * <p>C'est la route publique : sans ce controle, connaitre un identifiant de
     * partenaire et une cle suffirait a lire le lieu d'autrui. Le refus est un
     * 404 dans TOUS les cas -- partenaire inconnu, partenaire d'autrui, aucune
     * creation sous cette cle -- pour la meme raison qu'en AP 2.1 b : ne jamais
     * reveler l'existence d'une ressource d'autrui.</p>
     */
    @Transactional(readOnly = true)
    public PlaceResponse findByIdempotencyKeyAuthorized(UUID partnerId, String idempotencyKey, String actorId) {
        if (partners == null) {
            throw new ApiException("PARTNER_VALIDATION_UNAVAILABLE", "Validation partenaire indisponible",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        boolean mine = partners.findById(partnerId)
                .map(partner -> partner.getOwnerUserId().equals(actorId))
                .orElse(false);
        PlaceResponse found = mine ? findByIdempotencyKey(partnerId, idempotencyKey) : null;
        if (found == null) {
            throw new ApiException("PLACE_NOT_FOUND", "Aucun lieu ne correspond a cette demande",
                    HttpStatus.NOT_FOUND);
        }
        return found;
    }

    /**
     * Un slug libre, par suffixe deterministe (F0.2).
     *
     * <p>Le suffixe tient aux huit premiers caracteres de l'identifiant du lieu :
     * rejoue, il produit le meme slug. S'il est pris lui aussi -- un rejeu, donc --
     * on le rend tel quel : la porte 3 reconnaitra le doublon.</p>
     */
    private String uniqueSlug(String desired, UUID placeId) {
        if (!placeRepository.existsBySlug(desired)) {
            return desired;
        }
        return desired + "-" + placeId.toString().substring(0, 8);
    }

    /**
     * Reuses media-service assets for a newly approved suggestion. Existing canonical
     * places are deliberately untouched so their curated cover/gallery is preserved.
     */
    public void attachApprovedSuggestionMedia(UUID placeId, List<ApprovedMediaReference> references) {
        if (references == null || references.isEmpty()) return;
        Place place = placeRepository.findDetailedById(placeId)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
        if (!place.getMedia().isEmpty()) return;
        for (ApprovedMediaReference reference : references) {
            PlaceMedia media = new PlaceMedia();
            media.setPlace(place);
            media.setMediaId(reference.mediaId());
            media.setUrl(reference.contentUrl());
            media.setType(reference.type());
            media.setDisplayOrder(reference.displayOrder());
            place.getMedia().add(media);
        }
        Place saved = placeRepository.save(place);
        eventPublisher.publishUpdated(saved);
    }

    public record ApprovedMediaReference(UUID mediaId, String contentUrl, MediaType type, int displayOrder) { }

    public PlaceResponse update(UUID id, PlaceRequest request) {
        return updateInternal(id, request);
    }

    public PlaceResponse updateAuthorized(UUID id, PlaceRequest request, String actorId, boolean admin) {
        Place place = placeRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));

        if (!admin) {
            if (partners == null) {
                throw new ApiException("PARTNER_VALIDATION_UNAVAILABLE", "Validation partenaire indisponible", HttpStatus.SERVICE_UNAVAILABLE);
            }
            PartnerReadModel partner = partners.findByOwnerUserId(actorId)
                    .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
            if (!partner.getPartnerId().equals(place.getPartnerId())) {
                throw new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND);
            }
            if (!partner.isApproved()) {
                throw new ApiException("PARTNER_NOT_APPROVED", "Le partenaire doit etre approuve", HttpStatus.CONFLICT);
            }
            if (request.getPartnerId() != null && !request.getPartnerId().equals(place.getPartnerId())) {
                throw new ApiException("PLACE_PROTECTED_FIELD", "Le proprietaire du lieu ne peut pas etre modifie", HttpStatus.BAD_REQUEST);
            }
            if (request.getStatus() != null && request.getStatus() != place.getStatus()) {
                throw new ApiException("PLACE_PROTECTED_FIELD", "Le statut du lieu ne peut pas etre modifie ici", HttpStatus.BAD_REQUEST);
            }
        }
        return updateInternal(place, request, admin, admin ? null : actorId);
    }

    /**
     * Remplace la galerie d'un lieu, sans toucher au reste (P2 e).
     *
     * <p>Les memes controles de propriete que {@link #updateAuthorized} : le lieu
     * appartient au partenaire du compte, et ce partenaire est approuve. Rien
     * d'autre du lieu n'est lu dans la requete, donc rien d'autre ne peut etre
     * efface -- c'est la raison d'etre de cette route.</p>
     *
     * <p>L'evenement {@code place.updated} part comme pour toute modification :
     * c'est lui qui emmene la couverture jusqu'au catalogue puis jusqu'aux cartes
     * d'Explorer (P2 d).</p>
     */
    public PlaceResponse updateMediaAuthorized(UUID id, List<PlaceRequest.PlaceMediaRequest> media,
            String actorId, boolean admin) {
        Place place = placeRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
        if (!admin) {
            if (partners == null) {
                throw new ApiException("PARTNER_VALIDATION_UNAVAILABLE", "Validation partenaire indisponible", HttpStatus.SERVICE_UNAVAILABLE);
            }
            PartnerReadModel partner = partners.findByOwnerUserId(actorId)
                    .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
            if (!partner.getPartnerId().equals(place.getPartnerId())) {
                throw new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND);
            }
            if (!partner.isApproved()) {
                throw new ApiException("PARTNER_NOT_APPROVED", "Le partenaire doit etre approuve", HttpStatus.CONFLICT);
            }
        }
        applyMedia(place, media, admin ? null : actorId);
        Place saved = placeRepository.save(place);
        eventPublisher.publishUpdated(saved);
        return PlaceResponse.from(placeRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    private PlaceResponse updateInternal(UUID id, PlaceRequest request) {
        Place place = placeRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
        return updateInternal(place, request, true, null);
    }

    private PlaceResponse updateInternal(Place place, PlaceRequest request, boolean protectedFieldsAllowed, String actorId) {
        UUID owner = place.getPartnerId();
        PlaceStatus status = place.getStatus();
        boolean verified = place.isVerified();

        String slug = resolveSlug(request.getSlug(), request.getName());
        if (!place.getSlug().equals(slug) && placeRepository.existsBySlug(slug)) {
            throw new ApiException("PLACE_SLUG_EXISTS", "Ce slug de lieu existe deja", HttpStatus.CONFLICT);
        }

        applyRequest(place, request, actorId);
        if (!protectedFieldsAllowed) {
            place.setPartnerId(owner);
            place.setStatus(status);
            place.setVerified(verified);
        }
        place.setSlug(slug);
        Place saved = placeRepository.save(place);
        eventPublisher.publishUpdated(saved);
        return PlaceResponse.from(placeRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional(readOnly = true)
    public Page<AdminPlaceResponse> adminSearch(String search, PlaceStatus status, Long categoryId, Long regionId,
            UUID cityId, Long districtId, UUID partnerId, Boolean verified, Instant createdFrom, Instant createdTo,
            Pageable pageable) {
        Specification<Place> specification = (root, query, cb) -> cb.conjunction();
        if (search != null && !search.isBlank()) specification = specification.and((root, query, cb) -> cb.like(cb.lower(root.get("name")), "%" + search.trim().toLowerCase() + "%"));
        if (status != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("status"), status));
        if (categoryId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("category").get("id"), categoryId));
        if (regionId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("region").get("id"), regionId));
        if (cityId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("city").get("id"), cityId));
        if (districtId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("district").get("id"), districtId));
        if (partnerId != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("partnerId"), partnerId));
        if (verified != null) specification = specification.and((root, query, cb) -> cb.equal(root.get("verified"), verified));
        if (createdFrom != null) specification = specification.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), createdFrom));
        if (createdTo != null) specification = specification.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("createdAt"), createdTo));
        return placeRepository.findAll(specification, pageable).map(AdminPlaceResponse::from);
    }

    /**
     * Returns only the authenticated partner's published places. Published is deliberate:
     * event-service accepts only active (published) place read-model entries for events.
     */
    @Transactional(readOnly = true)
    public Page<PartnerPlaceResponse> findMyPublishedPlaces(String actorId, Pageable pageable) {
        if (partners == null) {
            throw new ApiException("PARTNER_VALIDATION_UNAVAILABLE", "Validation partenaire indisponible", HttpStatus.SERVICE_UNAVAILABLE);
        }

        PartnerReadModel partner = partners.findByOwnerUserId(actorId)
                .orElseThrow(() -> new ApiException("PARTNER_NOT_FOUND", "Partenaire introuvable", HttpStatus.NOT_FOUND));
        if (!partner.isApproved()) {
            throw new ApiException("PARTNER_NOT_APPROVED", "Le partenaire doit etre approuve", HttpStatus.CONFLICT);
        }

        return adminSearch(null, PlaceStatus.PUBLISHED, null, null, null, null,
                partner.getPartnerId(), null, null, null, pageable)
                .map(PartnerPlaceResponse::from);
    }

    @Transactional(readOnly = true)
    public AdminPlaceResponse adminDetail(UUID id) {
        return AdminPlaceResponse.from(placeRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND)));
    }

    public AdminPlaceResponse updateStatus(UUID id, PlaceStatusRequest request) {
        Place place = placeRepository.findDetailedById(id)
                .orElseThrow(() -> new ApiException("PLACE_NOT_FOUND", "Lieu introuvable", HttpStatus.NOT_FOUND));
        place.setStatus(request.status());
        place.setVerified(request.verified());
        Place saved = placeRepository.save(place);
        eventPublisher.publishUpdated(saved);
        return AdminPlaceResponse.from(saved);
    }

    /**
     * @param actorId le compte qui agit, ou {@code null} sur la route
     *                d'administration -- il n'y a alors pas de proprietaire de
     *                media a comparer (AP 1.2).
     */
    private void applyRequest(Place place, PlaceRequest request, String actorId) {
        Region region = regionService.getEntityById(request.getRegionId());
        City city = cityService.getEntityById(request.getCityId());
        if (!city.isActive()) {
            throw new ApiException("CITY_INACTIVE", "La ville selectionnee n'est pas active", HttpStatus.BAD_REQUEST);
        }
        if (!city.getRegion().getId().equals(region.getId())) {
            throw new ApiException("CITY_REGION_MISMATCH", "La ville n'appartient pas a cette region", HttpStatus.BAD_REQUEST);
        }

        District district = null;
        if (request.getDistrictId() != null) {
            district = districtService.getEntityById(request.getDistrictId());
            if (!district.getCity().getId().equals(city.getId())) {
                throw new ApiException("DISTRICT_CITY_MISMATCH", "Le quartier n'appartient pas a cette ville", HttpStatus.BAD_REQUEST);
            }
        }

        PlaceCategory category = categoryService.getById(request.getCategoryId());

        place.setPartnerId(request.getPartnerId());
        place.setCategory(category);
        place.setRegion(region);
        place.setCity(city);
        place.setDistrict(district);
        place.setName(request.getName());
        place.setDescription(request.getDescription());
        place.setLatitude(request.getLatitude());
        place.setLongitude(request.getLongitude());
        place.setAddress(request.getAddress());
        String requestedCountry = request.getCountryCode() == null || request.getCountryCode().isBlank() ? null
                : request.getCountryCode().trim().toUpperCase(java.util.Locale.ROOT);
        if (requestedCountry != null && region.getCountryCode() != null
                && !requestedCountry.equalsIgnoreCase(region.getCountryCode())) {
            throw new ApiException("COUNTRY_REGION_MISMATCH", "Le pays ne correspond pas a la region selectionnee",
                    HttpStatus.BAD_REQUEST);
        }
        place.setCountryCode(requestedCountry == null ? region.getCountryCode() : requestedCountry);
        place.setPhone(request.getPhone());
        place.setWebsite(request.getWebsite());
        if (request.getStatus() != null) {
            place.setStatus(request.getStatus());
        }

        applyMedia(place, request.getMedia(), actorId);

        place.getSchedules().clear();
        if (request.getSchedules() != null) {
            for (PlaceRequest.PlaceScheduleRequest scheduleRequest : request.getSchedules()) {
                PlaceSchedule schedule = new PlaceSchedule();
                schedule.setPlace(place);
                schedule.setDayOfWeek(scheduleRequest.getDayOfWeek());
                schedule.setOpenTime(scheduleRequest.getOpenTime());
                schedule.setCloseTime(scheduleRequest.getCloseTime());
                place.getSchedules().add(schedule);
            }
        }
    }

    /**
     * Pose la galerie d'un lieu, dans l'ordre donne (P2 a, c et e).
     *
     * <p>Extraite de {@code applyRequest} pour que la route dediee aux photos et
     * la creation complete suivent exactement la meme regle : une seule definition
     * de ce qu'est une galerie valide.</p>
     */
    private void applyMedia(Place place, List<PlaceRequest.PlaceMediaRequest> requested, String actorId) {
        /*
         * AP 1.2. Un media rattache doit appartenir a l'appelant.
         *
         * <p>P2 a a ouvert le champ {@code mediaId} ; sans ce controle, un
         * partenaire approuve pouvait poser sur SA fiche la photo de quelqu'un
         * d'autre, et elle apparaissait dans Explorer et dans la recherche.</p>
         *
         * <p>{@code actorId} est nul sur la route d'ADMINISTRATION, qui importe des
         * lieux de reference sans partenaire : il n'y a alors pas de proprietaire
         * a comparer, et c'est un administrateur qui agit.</p>
         */
        if (mediaOwnership != null && actorId != null && requested != null) {
            mediaOwnership.requireOwnedMedia(
                    requested.stream().map(PlaceRequest.PlaceMediaRequest::getMediaId)
                            .filter(java.util.Objects::nonNull).toList(),
                    actorId);
        }
        place.getMedia().clear();
        if (requested != null) {
            if (requested.size() > MAX_PLACE_MEDIA) {
                throw new ApiException("PLACE_MEDIA_LIMIT",
                        "Un lieu ne peut pas porter plus de " + MAX_PLACE_MEDIA + " photos", HttpStatus.BAD_REQUEST);
            }
            int order = 0;
            for (PlaceRequest.PlaceMediaRequest mediaRequest : requested) {
                /*
                 * P2 a et c. L'identifiant de media-service, ou une URL, mais pas
                 * rien.
                 *
                 * <p>`url` etait obligatoire et `mediaId` n'existait pas : un
                 * partenaire ne pouvait rattacher aucun media televerse. La
                 * colonne `place_media.url` est NOT NULL depuis V1, donc on
                 * compose le chemin CANONIQUE du contenu quand l'appelant n'en
                 * donne pas -- une route, jamais une URL signee.</p>
                 */
                if (mediaRequest.getMediaId() == null
                        && (mediaRequest.getUrl() == null || mediaRequest.getUrl().isBlank())) {
                    throw new ApiException("PLACE_MEDIA_INVALID",
                            "Chaque photo doit porter un identifiant de media ou une URL", HttpStatus.BAD_REQUEST);
                }
                PlaceMedia media = new PlaceMedia();
                media.setPlace(place);
                media.setMediaId(mediaRequest.getMediaId());
                media.setUrl(mediaRequest.getUrl() == null || mediaRequest.getUrl().isBlank()
                        ? mediaContentPath(mediaRequest.getMediaId())
                        : mediaRequest.getUrl());
                media.setType(mediaRequest.getType());
                /*
                 * L'ordre vient de la POSITION dans la liste, et non du champ
                 * envoye : la premiere photo est la couverture, et c'est ce que
                 * l'ecran promet. Deux photos portant le meme `displayOrder`
                 * violeraient de surcroit la cle primaire (place_id, display_order).
                 */
                media.setDisplayOrder(order++);
                place.getMedia().add(media);
            }
        }
    }

    /**
     * Le chemin canonique du contenu d'un media (P2 c).
     *
     * <p>Une ROUTE, pas une URL signee : elle reste juste indefiniment, et
     * media-service y applique ses propres regles d'acces. L'application prefere
     * de toute facon {@code mediaId} et demande la vignette ; cette valeur ne sert
     * qu'a honorer la contrainte {@code NOT NULL} de la colonne, posee en V1 bien
     * avant que les medias aient un identifiant.</p>
     */
    private static String mediaContentPath(UUID mediaId) {
        return "/api/v1/media/" + mediaId + "/content";
    }

    private String resolveSlug(String slug, String name) {
        if (slug != null && !slug.isBlank()) {
            return slug;
        }
        return SlugUtil.slugify(name);
    }
}
