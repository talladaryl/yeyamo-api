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
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Remet le catalogue en phase avec le STATUT REEL de chaque lieu (P1 b).
 *
 * <p><strong>Ce qu'on a constate.</strong> Deux documents PLACE restent inactifs
 * dans {@code yeyamo_discovery} -- Concorde et Daryl -- parce que leur actif de
 * catalogue est {@code DRAFT} : {@code DiscoveryEventConsumer:36} lit le statut de
 * l'ACTIF, pas celui du lieu. Le seul mecanisme qui remettait les deux en phase,
 * {@link PublishedPlaceResyncBackfill}, est a usage unique : sa marque
 * {@code place.publication_resync.v1} est posee depuis le deploiement de H2, et il
 * ne republiera plus jamais. Tout lieu dont le statut a change APRES ce
 * deploiement sans que l'evenement n'aboutisse reste donc desaccorde pour
 * toujours, sans qu'aucun journal ne le dise.</p>
 *
 * <p><strong>En quoi celui-ci differe de son aine.</strong> Le v1 ne republiait
 * que les lieux {@code PUBLISHED} : il ne pouvait donc PAS corriger un actif reste
 * publie alors que le lieu a ete archive, et il ne voyait pas un lieu publie apres
 * sa propre execution. Celui-ci republie l'etat de TOUS les lieux, quel que soit
 * leur statut : place-service est la source de verite d'un statut de lieu, et le
 * catalogue doit en etre le miroir exact. C'est la seule formulation qui ne laisse
 * aucun cas de cote.</p>
 *
 * <p><strong>Il ne change RIEN dans place-service.</strong> Aucune ecriture sur un
 * lieu : il redit ce qui est deja vrai. C'est ce qui le distingue de
 * {@link PartnerPlacePublicationBackfill}, qui PUBLIE des brouillons -- celui-la
 * change un statut, et seulement pour un partenaire approuve. Les trois marques
 * sont distinctes, et les trois rattrapages sont necessaires.</p>
 *
 * <p><strong>Idempotent.</strong> La marque est ecrite dans la meme transaction
 * que les republications : un redemarrage ne republie rien. Et meme republie,
 * {@code synchronizeLegacyPlace} est une mise a jour par
 * {@code (source, externalId)} : elle ne cree jamais de doublon.</p>
 *
 * <p>Le journal ne porte qu'un compte. Jamais un nom d'etablissement, jamais une
 * adresse.</p>
 */
@Component
public class PlaceCatalogStatusResyncBackfill implements ApplicationRunner {

    /** Change d'identifiant si une nouvelle resynchronisation devient necessaire. */
    static final String RUN_ID = "place.catalog_status_resync.v1";

    /**
     * Une borne, pour qu'un demarrage ne se transforme jamais en deversement.
     *
     * <p>La production compte une dizaine de lieux ; cette borne n'existe que pour
     * le jour ou elle en comptera dix mille. Au-dela, le journal le dit et le
     * rattrapage se marque quand meme : la suite passera par la synchronisation
     * ordinaire, lieu par lieu.</p>
     */
    static final int MAX_PLACES = 5000;

    private static final Logger log = LoggerFactory.getLogger(PlaceCatalogStatusResyncBackfill.class);

    private final PlaceRepository places;
    private final PlacePublicationBackfillRepository marks;
    private final PlaceEventPublisher events;

    public PlaceCatalogStatusResyncBackfill(PlaceRepository places, PlacePublicationBackfillRepository marks,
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
            log.warn("event=PLACE_CATALOG_STATUS_RESYNC_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    /** Visible pour les tests : le travail, sans le demarrage. */
    @Transactional
    public int resyncOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<Place> all = places.findAll();
        int republished = 0;
        for (Place place : all) {
            if (republished >= MAX_PLACES) {
                log.warn("event=PLACE_CATALOG_STATUS_RESYNC_TRUNCATED limit={} total={}", MAX_PLACES, all.size());
                break;
            }
            // Aucune ecriture sur le lieu : seulement la republication de son etat.
            events.publishUpdated(place);
            republished++;
        }
        marks.save(new PlacePublicationBackfillEntity(RUN_ID, republished, Instant.now()));
        log.info("event=PLACE_CATALOG_STATUS_RESYNC_DONE runId={} republished={}", RUN_ID, republished);
        return republished;
    }
}
