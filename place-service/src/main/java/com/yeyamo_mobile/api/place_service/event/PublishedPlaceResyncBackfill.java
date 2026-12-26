package com.yeyamo_mobile.api.place_service.event;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Reemet l'etat PUBLIE de chaque etablissement, pour que le catalogue et la
 * decouverte se remettent d'aplomb (H2 1.1).
 *
 * <p><strong>Ce qu'on a constate.</strong> Cinq etablissements d'un partenaire
 * sont {@code PUBLISHED} dans place-service ; dans catalog-service, trois sont
 * {@code PUBLISHED} et deux restent {@code DRAFT}, et
 * {@code catalog_processed_events} ne contient que cinq {@code place.created} --
 * aucun {@code place.updated} n'a jamais ete consomme. Les deux retardataires
 * ont donc ete crees avec un statut brouillon, et leur passage a publie n'a
 * jamais traverse la chaine : ni le catalogue, ni l'index de decouverte ne le
 * savent.</p>
 *
 * <p><strong>Ce que fait ce rattrapage.</strong> Il republie {@code place.updated}
 * pour chaque lieu {@code PUBLISHED}, sans rien modifier dans place-service --
 * il ne CHANGE aucun statut, il le redit. catalog-service recopie alors l'actif
 * avec le bon statut, emet {@code catalog.asset.synchronized}, et
 * discovery-service active le document. C'est le seul chemin qui remet en phase
 * un catalogue qui a rate une transition.</p>
 *
 * <p><strong>Pourquoi il ne double pas
 * {@link PartnerPlacePublicationBackfill}.</strong> Celui-la PUBLIE des
 * brouillons -- il change un statut, et seulement pour un partenaire approuve.
 * Celui-ci ne change rien : il reaffirme ce qui est deja publie, quelle qu'en
 * soit l'origine. Les deux sont necessaires, et leurs marques sont distinctes.</p>
 *
 * <p><strong>Idempotent.</strong> La marque est ecrite dans la meme transaction
 * que les republications : un redemarrage ne republie rien. Et meme republie,
 * {@code synchronizeLegacyPlace} est une mise a jour par
 * {@code (source, externalId)} : elle ne cree jamais de doublon.</p>
 *
 * <p>Le journal ne porte qu'un compte et un statut : jamais un nom
 * d'etablissement, jamais une adresse.</p>
 */
@Component
public class PublishedPlaceResyncBackfill implements ApplicationRunner {

    /** Change d'identifiant si une nouvelle resynchronisation devient necessaire. */
    static final String RUN_ID = "place.publication_resync.v1";

    private static final Logger log = LoggerFactory.getLogger(PublishedPlaceResyncBackfill.class);

    private final PlaceRepository places;
    private final PlacePublicationBackfillRepository marks;
    private final PlaceEventPublisher events;

    public PublishedPlaceResyncBackfill(PlaceRepository places, PlacePublicationBackfillRepository marks,
            PlaceEventPublisher events) {
        this.places = places;
        this.marks = marks;
        this.events = events;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            resyncOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : il sera retente.
            log.warn("event=PUBLISHED_PLACE_RESYNC_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    /** Visible pour les tests : le travail, sans le demarrage. */
    @Transactional
    public int resyncOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<Place> published = places.findByStatus(PlaceStatus.PUBLISHED);
        for (Place place : published) {
            // Aucune ecriture sur le lieu : seulement la republication de son etat.
            events.publishUpdated(place);
        }
        marks.save(new PlacePublicationBackfillEntity(RUN_ID, published.size(), Instant.now()));
        log.info("event=PUBLISHED_PLACE_RESYNC_DONE runId={} republished={}", RUN_ID, published.size());
        return published.size();
    }
}
