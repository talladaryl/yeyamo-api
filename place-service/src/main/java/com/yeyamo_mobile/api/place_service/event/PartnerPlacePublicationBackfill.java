package com.yeyamo_mobile.api.place_service.event;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Publie une fois les etablissements qu'un partenaire approuve avait crees et que
 * l'ancien comportement avait laisses en brouillon (T2-B 1.6).
 *
 * <p><strong>Le defaut repare.</strong> Jusqu'a T2-B, l'application envoyait
 * {@code status: 'DRAFT'} en dur a la creation d'un etablissement, et le type
 * qu'elle exposait n'autorisait meme pas {@code PUBLISHED}. Le lieu restait donc
 * brouillon, et un brouillon n'est visible NULLE PART : les listes publiques
 * filtrent toutes sur {@code PUBLISHED} ({@code PlaceService:120}), l'indexeur de
 * decouverte n'active que ce qui est publie, et la file de validation de la
 * console regarde {@code PENDING}. D'ou le message « enregistre en brouillon, en
 * attente de validation » suivi de rien du tout, nulle part.</p>
 *
 * <p><strong>Ce qui est publie, et ce qui ne l'est pas.</strong> Uniquement un
 * lieu {@code DRAFT} qui porte un {@code partnerId} dont le dossier est
 * {@code APPROVED} aujourd'hui. Sont laisses tels quels :</p>
 * <ul>
 *   <li>un lieu {@code PENDING} -- c'est une proposition, elle attend une
 *       decision humaine, et Daryl la publiera depuis la console ;</li>
 *   <li>un lieu sans partenaire -- personne n'en repond ;</li>
 *   <li>un lieu dont le partenaire n'est plus approuve -- refuse, suspendu ou
 *       supprime : le publier contournerait la decision de l'administration ;</li>
 *   <li>un lieu {@code ARCHIVED} ou {@code SUSPENDED} -- une decision a deja ete
 *       prise.</li>
 * </ul>
 *
 * <p>Chaque publication republie {@code place.updated}, ce qui refait traverser
 * toute la chaine d'indexation : catalog-service recopie l'actif, emet
 * {@code catalog.asset.synchronized}, et discovery-service active le document.
 * C'est le seul moyen de rendre visible un lieu dont l'evenement d'origine
 * portait un statut brouillon.</p>
 *
 * <p>Idempotent : la ligne de marquage est ecrite dans la meme transaction que
 * les publications, donc un redemarrage ne republie rien.</p>
 */
@Component
public class PartnerPlacePublicationBackfill implements ApplicationRunner {
    /** Change d'identifiant si un nouveau rattrapage complet devient necessaire. */
    static final String RUN_ID = "place.partner_publication.v1";

    private static final Logger log = LoggerFactory.getLogger(PartnerPlacePublicationBackfill.class);

    private final PlaceRepository places;
    private final PartnerReadModelRepository partners;
    private final PlacePublicationBackfillRepository marks;
    private final PlaceEventPublisher events;

    public PartnerPlacePublicationBackfill(PlaceRepository places, PartnerReadModelRepository partners,
            PlacePublicationBackfillRepository marks, PlaceEventPublisher events) {
        this.places = places;
        this.partners = partners;
        this.marks = marks;
        this.events = events;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        publishOnce();
    }

    @Transactional
    public int publishOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<Place> drafts = places.findByStatus(PlaceStatus.DRAFT);
        int published = 0;
        int skipped = 0;
        for (Place place : drafts) {
            if (!deservesPublication(place)) {
                skipped++;
                continue;
            }
            place.setStatus(PlaceStatus.PUBLISHED);
            place.setClaimed(true);
            Place saved = places.save(place);
            events.publishUpdated(saved);
            published++;
        }
        marks.save(new PlacePublicationBackfillEntity(RUN_ID, published, Instant.now()));
        log.info("event=PARTNER_PLACE_PUBLICATION_BACKFILL_DONE runId={} published={} skipped={}",
                RUN_ID, published, skipped);
        return published;
    }

    /** Un brouillon qui appartient a un partenaire approuve, et rien d'autre. */
    boolean deservesPublication(Place place) {
        if (place.getStatus() != PlaceStatus.DRAFT) return false;
        if (place.getPartnerId() == null) return false;
        PartnerReadModel partner = partners.findById(place.getPartnerId()).orElse(null);
        return partner != null && partner.isApproved();
    }
}
