package com.yeyamo_mobile.api.analytics_service.service.projection;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.analytics_service.event.AnalyticsDomainEvent;
import com.yeyamo_mobile.api.analytics_service.models.CatalogAssetDimension;
import com.yeyamo_mobile.api.analytics_service.models.ContentDimension;
import com.yeyamo_mobile.api.analytics_service.models.PartnerAnalytics;
import com.yeyamo_mobile.api.analytics_service.models.PartnerDimension;
import com.yeyamo_mobile.api.analytics_service.repository.CatalogAssetDimensionRepository;
import com.yeyamo_mobile.api.analytics_service.repository.ContentDimensionRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerAnalyticsRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerDimensionRepository;

/**
 * Les chiffres quotidiens d'un partenaire (G4 R76).
 *
 * <p><strong>Cause racine du tableau de bord vide.</strong> La resolution du
 * partenaire ne regardait que deux choses : un {@code partnerId} dans la charge
 * utile, puis un actif de catalogue. Or aucun evenement metier ne porte
 * {@code partnerId} -- ni {@code booking.confirmed}, ni
 * {@code interaction.post.viewed} -- et le chemin par le catalogue etait faux
 * DEUX fois :</p>
 *
 * <ol>
 *   <li>{@code analytics_catalog_dimensions} est indexe sur l'identifiant
 *       PROPRE de l'actif de catalogue, tandis que les evenements metier
 *       portent {@code placeId} ou {@code activityId} : la recherche par
 *       identifiant ne trouvait rien ;</li>
 *   <li>et quand elle trouvait, {@code ownerId} vaut l'identifiant du
 *       PARTENAIRE ({@code LegacyPlaceEventConsumer} le passe tel quel a
 *       {@code synchronizeLegacyPlace}), alors qu'il etait compare a
 *       {@code PartnerDimension.ownerUserId}, qui vaut l'identifiant du compte
 *       d'authentification. Un UUID compare a un entier : la comparaison ne
 *       pouvait jamais etre vraie.</li>
 * </ol>
 *
 * <p>C'est la meme famille de defaut que {@code /places/nearby}, ou
 * {@code cities.id} (bigint) etait compare a {@code city_id_uuid} (uuid).</p>
 *
 * <p>Les deux champs qui resolvent reellement etaient la, inutilises :
 * {@code ownerUserId}, que booking-service pose dans chacune de ses charges
 * utiles, et {@code authorId}, que {@code ContentDimension} garde pour chaque
 * publication. Tous deux valent l'identifiant du compte, donc
 * {@code PartnerDimension.ownerUserId}.</p>
 */
@Component
public class PartnerAnalyticsProjection implements AnalyticsProjection {
    private static final Logger log = LoggerFactory.getLogger(PartnerAnalyticsProjection.class);

    private final PartnerAnalyticsRepository analytics;
    private final PartnerDimensionRepository partners;
    private final CatalogAssetDimensionRepository assets;
    private final ContentDimensionRepository contents;

    public PartnerAnalyticsProjection(PartnerAnalyticsRepository analytics, PartnerDimensionRepository partners,
            CatalogAssetDimensionRepository assets, ContentDimensionRepository contents) {
        this.analytics = analytics;
        this.partners = partners;
        this.assets = assets;
        this.contents = contents;
    }

    @Override
    public int order() {
        return 40;
    }

    @Override
    public boolean supports(AnalyticsDomainEvent event) {
        String type = event.eventType();
        return type.startsWith("interaction.") || type.startsWith("booking.")
                || type.startsWith("content.post.") || type.startsWith("ticket.");
    }

    @Override
    public void project(AnalyticsDomainEvent event) {
        PartnerAnalytics.Increment increment = increment(event);
        if (increment.isEmpty()) {
            return;
        }
        UUID partnerId = resolvePartner(event);
        if (partnerId == null) {
            /*
             * Un evenement qui compte mais qu'on n'a pas su rattacher : c'est
             * exactement ce qui vidait le tableau de bord, et cela se voyait
             * nulle part. Le type suffit a diagnostiquer -- aucune valeur de la
             * charge utile n'est journalisee.
             */
            log.info("event=PARTNER_ANALYTICS_UNATTRIBUTED eventType={}", event.eventType());
            return;
        }
        LocalDate date = ProjectionSupport.date(event);
        UUID id = ProjectionSupport.id("partner-analytics", partnerId, date);
        PartnerAnalytics projection = analytics.findById(id).orElseGet(PartnerAnalytics::new);
        projection.setId(id);
        projection.setPartnerId(partnerId);
        projection.setStatDate(date);
        if (projection.apply(event.eventId(), increment)) {
            analytics.save(projection);
        }
    }

    /**
     * Ce que cet evenement ajoute.
     *
     * <p>{@code booking.checked_in} et {@code ticket.validated} nourrissent le
     * MEME compteur d'entrees scannees : du point de vue du partenaire, une
     * personne qui entre est une personne qui entre, que ce soit sur une
     * reservation ou sur un billet.</p>
     */
    private PartnerAnalytics.Increment increment(AnalyticsDomainEvent event) {
        String type = event.eventType();
        long views = type.equals("interaction.post.viewed") ? 1 : 0;
        long bookings = type.equals("booking.confirmed") ? 1 : cancellation(type) ? -1 : 0;
        long guests = bookings == 0 ? 0 : bookings * quantity(event);
        long reviews = type.equals("interaction.review.created") ? 1 : 0;
        BigDecimal rating = reviews == 0 ? BigDecimal.ZERO : ProjectionSupport.decimal(event.payload(), "rating");
        BigDecimal amount = amountOf(event, type);
        long checkIns = type.equals("interaction.checkin.created") ? 1 : 0;
        long ticketsIssued = type.equals("ticket.issued") ? Math.max(1, quantity(event)) : 0;
        long scannedEntries = type.equals("ticket.validated") ? 1
                : type.equals("booking.checked_in") ? Math.max(1, quantity(event)) : 0;
        return new PartnerAnalytics.Increment(views, bookings, guests, reviews, rating, amount,
                checkIns, ticketsIssued, scannedEntries);
    }

    /**
     * Une annulation, tardive ou non.
     *
     * <p>{@code booking.cancelled_late} etait ignore : une annulation hors
     * delai laissait donc la reservation, ses personnes et son montant sur le
     * tableau de bord pour toujours.</p>
     */
    private boolean cancellation(String type) {
        return type.equals("booking.cancelled") || type.equals("booking.cancelled_late");
    }

    /**
     * Ce que l'evenement ajoute au montant DU sur place.
     *
     * <p>Une annulation tardive ne defait pas tout : le partenaire garde
     * {@code amountRetained}. On retire donc le montant MOINS ce qui reste du,
     * et jamais plus -- sans quoi une annulation tardive effacerait une somme
     * que le partenaire va bel et bien encaisser a l'accueil.</p>
     *
     * <p>{@code booking.no_show} n'est pas traite : la place a ete tenue, la
     * reservation reste due. C'est un choix, pas un oubli.</p>
     */
    private BigDecimal amountOf(AnalyticsDomainEvent event, String type) {
        if (type.equals("booking.confirmed")) {
            return ProjectionSupport.decimal(event.payload(), "amount");
        }
        if (!cancellation(type)) {
            return BigDecimal.ZERO;
        }
        BigDecimal amount = ProjectionSupport.decimal(event.payload(), "amount");
        BigDecimal retained = ProjectionSupport.decimal(event.payload(), "amountRetained");
        BigDecimal released = amount.subtract(retained);
        return (released.signum() < 0 ? BigDecimal.ZERO : released).negate();
    }

    /** Le nombre de personnes, quel que soit le nom que l'emetteur lui donne. */
    private long quantity(AnalyticsDomainEvent event) {
        String value = ProjectionSupport.text(event.payload(), "quantity", "partySize", "checkedInCount");
        if (value == null) {
            return 1;
        }
        try {
            return Math.max(0, Long.parseLong(value.trim()));
        } catch (NumberFormatException notANumber) {
            return 1;
        }
    }

    private UUID resolvePartner(AnalyticsDomainEvent event) {
        UUID direct = ProjectionSupport.uuid(event.payload(), "partnerId");
        if (direct != null) {
            return direct;
        }
        // G4. Le proprietaire du creneau, que booking-service pose partout.
        UUID byOwner = partnerOf(ProjectionSupport.text(event.payload(), "ownerUserId"));
        if (byOwner != null) {
            return byOwner;
        }
        // G4. L'auteur de la publication vue, garde par la dimension contenu.
        UUID byAuthor = partnerOf(authorOf(event));
        if (byAuthor != null) {
            return byAuthor;
        }
        UUID assetId = resolveAsset(event);
        CatalogAssetDimension asset = assetId == null ? null : assets.findById(assetId).orElse(null);
        if (asset == null || asset.getOwnerId() == null) {
            return null;
        }
        /*
         * `ownerId` d'un actif issu de place-service EST l'identifiant du
         * partenaire, pas celui du compte : on l'essaie comme tel avant de
         * retomber sur la recherche par proprietaire.
         */
        UUID asPartner = ProjectionSupport.parseUuid(asset.getOwnerId());
        if (asPartner != null && partners.findById(asPartner).isPresent()) {
            return asPartner;
        }
        return partnerOf(asset.getOwnerId());
    }

    private UUID partnerOf(String ownerUserId) {
        if (ownerUserId == null || ownerUserId.isBlank()) {
            return null;
        }
        return partners.findByOwnerUserId(ownerUserId).map(PartnerDimension::getPartnerId).orElse(null);
    }

    private String authorOf(AnalyticsDomainEvent event) {
        String direct = ProjectionSupport.text(event.payload(), "authorId");
        if (direct != null) {
            return direct;
        }
        UUID postId = ProjectionSupport.uuid(event.payload(), "postId");
        ContentDimension content = postId == null ? null : contents.findById(postId).orElse(null);
        return content == null ? null : content.getAuthorId();
    }

    private UUID resolveAsset(AnalyticsDomainEvent event) {
        UUID direct = ProjectionSupport.uuid(event.payload(), "catalogAssetId", "placeId", "activityId", "assetId");
        if (direct != null) {
            return direct;
        }
        UUID postId = ProjectionSupport.uuid(event.payload(), "postId");
        ContentDimension content = postId == null ? null : contents.findById(postId).orElse(null);
        return content == null ? null : content.getCatalogAssetId();
    }
}
