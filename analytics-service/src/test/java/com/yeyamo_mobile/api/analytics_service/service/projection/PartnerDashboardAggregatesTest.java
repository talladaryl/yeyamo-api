package com.yeyamo_mobile.api.analytics_service.service.projection;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.analytics_service.dto.PartnerDashboardSummary;
import com.yeyamo_mobile.api.analytics_service.event.AnalyticsDomainEvent;
import com.yeyamo_mobile.api.analytics_service.models.ContentDimension;
import com.yeyamo_mobile.api.analytics_service.models.PartnerAnalytics;
import com.yeyamo_mobile.api.analytics_service.models.PartnerDimension;
import com.yeyamo_mobile.api.analytics_service.repository.AnalyticsEventLogRepository;
import com.yeyamo_mobile.api.analytics_service.repository.CatalogAssetDimensionRepository;
import com.yeyamo_mobile.api.analytics_service.repository.ContentDimensionRepository;
import com.yeyamo_mobile.api.analytics_service.repository.KpiHistoryRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerAnalyticsRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerDimensionRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PlacePopularityRepository;
import com.yeyamo_mobile.api.analytics_service.repository.RegionActivityRepository;
import com.yeyamo_mobile.api.analytics_service.repository.UserEngagementRepository;
import com.yeyamo_mobile.api.analytics_service.service.AnalyticsQueryService;

/**
 * Le tableau de bord du partenaire, du flux d'evenements au chiffre affiche
 * (G4 R76).
 *
 * <p>Le scenario est celui de la recette : deux publications vues, une
 * reservation de 2 500 FCFA pour trois personnes, trois billets emis et deux
 * entrees scannees. Chaque chiffre est verifie separement, parce que c'est
 * precisement en les melangeant qu'on croit un tableau juste alors qu'il ne
 * l'est pas.</p>
 *
 * <p>Seule la PERSISTANCE est simulee : la projection et l'agregation sont les
 * vraies. Un double qui recalculerait lui-meme les totaux ne prouverait
 * rien.</p>
 */
class PartnerDashboardAggregatesTest {

    private static final String OWNER_AUTH_ID = "5";
    private static final UUID PARTNER_ID = UUID.fromString("d37633a9-3547-461a-9c93-b40b49f0649c");

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<UUID, PartnerAnalytics> stored = new LinkedHashMap<>();
    private final PartnerAnalyticsRepository analytics = mock(PartnerAnalyticsRepository.class);
    private final PartnerDimensionRepository partners = mock(PartnerDimensionRepository.class);
    private final ContentDimensionRepository contents = mock(ContentDimensionRepository.class);
    private final CatalogAssetDimensionRepository assets = mock(CatalogAssetDimensionRepository.class);

    PartnerDashboardAggregatesTest() {
        when(analytics.findById(any())).thenAnswer(call -> Optional.ofNullable(stored.get(call.getArgument(0))));
        when(analytics.save(any())).thenAnswer(call -> {
            PartnerAnalytics day = call.getArgument(0);
            stored.put(day.getId(), day);
            return day;
        });
        when(analytics.findByPartnerIdAndStatDateBetweenOrderByStatDateDesc(any(), any(), any()))
                .thenAnswer(call -> {
                    UUID partnerId = call.getArgument(0);
                    LocalDate from = call.getArgument(1);
                    LocalDate to = call.getArgument(2);
                    List<PartnerAnalytics> days = new ArrayList<>();
                    for (PartnerAnalytics day : stored.values()) {
                        if (partnerId.equals(day.getPartnerId())
                                && !day.getStatDate().isBefore(from) && !day.getStatDate().isAfter(to)) {
                            days.add(day);
                        }
                    }
                    days.sort(Comparator.comparing(PartnerAnalytics::getStatDate).reversed());
                    return days;
                });
        PartnerDimension dimension = new PartnerDimension();
        dimension.setPartnerId(PARTNER_ID);
        dimension.setOwnerUserId(OWNER_AUTH_ID);
        dimension.setStatus("APPROVED");
        when(partners.findByOwnerUserId(OWNER_AUTH_ID)).thenReturn(Optional.of(dimension));
        when(partners.findByOwnerUserId(org.mockito.ArgumentMatchers.argThat(
                owner -> !OWNER_AUTH_ID.equals(owner)))).thenReturn(Optional.empty());
        when(partners.findById(any())).thenReturn(Optional.empty());
        when(assets.findById(any())).thenReturn(Optional.empty());
    }

    @Test
    void theFiveIndicatorsOfTheRecetteScenarioAreEachExact() throws Exception {
        UUID firstPost = UUID.randomUUID();
        UUID secondPost = UUID.randomUUID();
        registerPost(firstPost);
        registerPost(secondPost);
        PartnerAnalyticsProjection projection = projection();

        // Deux publications vues.
        projection.project(event("interaction.post.viewed",
                "{\"postId\":\"" + firstPost + "\",\"userId\":\"41\"}"));
        projection.project(event("interaction.post.viewed",
                "{\"postId\":\"" + secondPost + "\",\"userId\":\"42\"}"));
        // Une randonnee reservee a 2 500 FCFA pour trois personnes.
        projection.project(event("booking.confirmed",
                "{\"bookingId\":\"" + UUID.randomUUID() + "\",\"userId\":\"41\",\"ownerUserId\":\""
                        + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500,\"currency\":\"XAF\"}"));
        // Trois billets emis.
        projection.project(event("ticket.issued",
                "{\"orderId\":\"" + UUID.randomUUID() + "\",\"partnerId\":\"" + PARTNER_ID
                        + "\",\"quantity\":3,\"amount\":9000,\"currency\":\"XAF\"}"));
        // Deux entrees scannees : un billet controle, et une reservation honoree.
        projection.project(event("ticket.validated",
                "{\"ticketId\":\"" + UUID.randomUUID() + "\",\"partnerId\":\"" + PARTNER_ID + "\"}"));
        projection.project(event("booking.checked_in",
                "{\"bookingId\":\"" + UUID.randomUUID() + "\",\"ownerUserId\":\"" + OWNER_AUTH_ID
                        + "\",\"quantity\":1,\"status\":\"CONFIRMED\"}"));

        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);

        assertAll(
                () -> assertEquals(2, summary.postViews(), "vues des publications"),
                () -> assertEquals(1, summary.confirmedBookings(), "reservations confirmees"),
                () -> assertEquals(3, summary.bookedGuests(), "personnes reservees"),
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.valueOf(2500)),
                        "montant a regler sur place"),
                () -> assertEquals("XAF", summary.currency(), "devise"),
                () -> assertEquals(3, summary.ticketsIssued(), "billets emis"),
                () -> assertEquals(2, summary.scannedEntries(), "entrees scannees"),
                () -> assertEquals(30, summary.periodDays(), "periode par defaut"),
                () -> assertEquals("Africa/Douala", summary.timezone(), "fuseau"));
    }

    @Test
    void aViewOnAPostOfTheCallersFileIsAttributedWithoutAnyCatalogAsset() throws Exception {
        UUID postId = UUID.randomUUID();
        registerPost(postId);

        projection().project(event("interaction.post.viewed",
                "{\"postId\":\"" + postId + "\",\"userId\":\"41\"}"));

        /*
         * Le coeur de la panne : une publication ordinaire n'est rattachee a
         * AUCUN actif de catalogue, et c'etait le seul chemin de resolution.
         */
        assertEquals(1, queries().partnerDashboardSummary(PARTNER_ID, 30).postViews());
    }

    @Test
    void aConfirmedBookingCarriesItsPartySizeAndItsAmount() throws Exception {
        projection().project(event("booking.confirmed",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500}"));

        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);
        assertAll(
                () -> assertEquals(1, summary.confirmedBookings()),
                () -> assertEquals(3, summary.bookedGuests()),
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.valueOf(2500))));
    }

    @Test
    void aCancellationTakesBackTheBookingItsGuestsAndItsAmount() throws Exception {
        PartnerAnalyticsProjection projection = projection();
        projection.project(event("booking.confirmed",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500}"));
        projection.project(event("booking.cancelled",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500}"));

        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);
        assertAll(
                () -> assertEquals(0, summary.confirmedBookings()),
                () -> assertEquals(0, summary.bookedGuests()),
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.ZERO)));
    }

    @Test
    void aCancelledOfferBookingGivesBackExactlyWhatItHadTaken() throws Exception {
        PartnerAnalyticsProjection projection = projection();
        /*
         * Le chemin des OFFRES emet une charge utile differente de celle des
         * activites : elle ne portait ni `quantity` ni `amount`. Trois personnes
         * a 2 500 FCFA, annulees, ne rendaient donc qu'UNE personne et ZERO
         * franc -- deux personnes et la totalite du montant restaient affichees.
         */
        projection.project(event("booking.confirmed",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500}"));
        projection.project(event("booking.cancelled",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID
                        + "\",\"quantity\":3,\"amount\":2500,\"amountRetained\":0,\"refundDue\":true}"));

        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);
        assertAll(
                () -> assertEquals(0, summary.confirmedBookings(), "reservations"),
                () -> assertEquals(0, summary.bookedGuests(), "personnes"),
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.ZERO), "montant"));
    }

    @Test
    void aLateCancellationLeavesTheRetainedAmountDue() throws Exception {
        PartnerAnalyticsProjection projection = projection();
        projection.project(event("booking.confirmed",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500}"));
        projection.project(event("booking.cancelled_late",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID
                        + "\",\"quantity\":3,\"amount\":2500,\"amountRetained\":1000}"));

        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);
        assertAll(
                () -> assertEquals(0, summary.confirmedBookings(),
                        "une annulation tardive reste une annulation"),
                () -> assertEquals(0, summary.bookedGuests(), "personnes"),
                /*
                 * 1 000 FCFA restent dus : le partenaire les encaissera. Les
                 * effacer mentirait dans l'autre sens.
                 */
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.valueOf(1000)),
                        "la somme retenue reste due"));
    }

    @Test
    void aNoShowKeepsTheBookingAndItsAmountDue() throws Exception {
        PartnerAnalyticsProjection projection = projection();
        projection.project(event("booking.confirmed",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3,\"amount\":2500}"));
        projection.project(event("booking.no_show",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"quantity\":3}"));

        // La place a ete tenue : la reservation reste due. C'est un choix ecrit.
        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);
        assertAll(
                () -> assertEquals(1, summary.confirmedBookings()),
                () -> assertEquals(3, summary.bookedGuests()),
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.valueOf(2500))),
                () -> assertEquals(0, summary.scannedEntries(),
                        "une absence n'est pas une entree scannee"));
    }

    @Test
    void theSameEventTwiceIsCountedOnce() throws Exception {
        AnalyticsDomainEvent replayed = event("ticket.issued",
                "{\"partnerId\":\"" + PARTNER_ID + "\",\"quantity\":3}");
        PartnerAnalyticsProjection projection = projection();

        projection.project(replayed);
        projection.project(replayed);

        /*
         * La reprise proposee dans le rapport REJOUE des evenements deja vus :
         * sans cette garantie, un rattrapage doublerait tous les chiffres.
         */
        assertEquals(3, queries().partnerDashboardSummary(PARTNER_ID, 30).ticketsIssued());
    }

    @Test
    void aSpontaneousCheckInIsNotCountedAsAScannedEntry() throws Exception {
        projection().project(event("interaction.checkin.created",
                "{\"ownerUserId\":\"" + OWNER_AUTH_ID + "\",\"userId\":\"41\"}"));

        // Un explorateur qui se declare sur un lieu n'est pas une entree controlee.
        assertEquals(0, queries().partnerDashboardSummary(PARTNER_ID, 30).scannedEntries());
    }

    @Test
    void anEventOfAnotherPartnerNeverLandsInThisDashboard() throws Exception {
        projection().project(event("ticket.issued",
                "{\"partnerId\":\"" + UUID.randomUUID() + "\",\"quantity\":7}"));

        assertEquals(0, queries().partnerDashboardSummary(PARTNER_ID, 30).ticketsIssued());
    }

    @Test
    void anEventWithNoResolvablePartnerIsDroppedRatherThanMisattributed() throws Exception {
        projection().project(event("booking.confirmed",
                "{\"userId\":\"41\",\"quantity\":2,\"amount\":1000}"));

        PartnerDashboardSummary summary = queries().partnerDashboardSummary(PARTNER_ID, 30);
        assertAll(
                () -> assertEquals(0, summary.confirmedBookings()),
                () -> assertEquals(0, summary.amountDueOnSite().compareTo(BigDecimal.ZERO)));
    }

    private void registerPost(UUID postId) {
        ContentDimension content = new ContentDimension();
        content.setPostId(postId);
        content.setAuthorId(OWNER_AUTH_ID);
        content.setCatalogAssetId(null);
        content.setStatus("PUBLISHED");
        when(contents.findById(postId)).thenReturn(Optional.of(content));
    }

    private PartnerAnalyticsProjection projection() {
        return new PartnerAnalyticsProjection(analytics, partners, assets, contents);
    }

    private AnalyticsQueryService queries() {
        return new AnalyticsQueryService(mock(KpiHistoryRepository.class),
                mock(AnalyticsEventLogRepository.class), mock(RegionActivityRepository.class),
                analytics, mock(PlacePopularityRepository.class), mock(UserEngagementRepository.class),
                366);
    }

    private AnalyticsDomainEvent event(String type, String payload) throws Exception {
        return new AnalyticsDomainEvent(UUID.randomUUID(), type, 1,
                Instant.now(), "test-service", "corr-1", "41", mapper.readTree(payload));
    }
}
