package com.yeyamo_mobile.api.event_service.partner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.EventVisibility;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Les sorties d'un partenaire non approuve sont exclues <em>dans la requete</em>, et
 * reviennent telles quelles a la reintegration : aucune republication n'est demandee
 * au partenaire.
 */
@SpringBootTest
@Transactional
class PartnerOfferVisibilityTests {

    private static final UUID PARTNER = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String OWNER = "owner-42";
    private static final Instant NOON = Instant.parse("2026-11-19T12:00:00Z");

    @Autowired private EventRepository events;
    @Autowired private PartnerStatusProjectionRepository partners;

    private UUID partnerEventId;
    private UUID explorerEventId;

    @BeforeEach
    void seed() {
        partnerEventId = events.save(event(OWNER)).getId();
        explorerEventId = events.save(event("explorer-7")).getId();
    }

    @Test
    @DisplayName("Un partenaire approuve : sa sortie est visible")
    void approvedPartnerOfferIsVisible() {
        partners.save(new PartnerStatusProjection(PARTNER, OWNER, "APPROVED", NOON));

        assertThat(visibleIds()).contains(partnerEventId, explorerEventId);
        assertThat(events.isHiddenByPartnerStatus(partnerEventId)).isFalse();
    }

    @Test
    @DisplayName("Un partenaire suspendu : sa sortie disparait des listes, celle de l'explorateur reste")
    void suspendedPartnerOfferIsHidden() {
        partners.save(new PartnerStatusProjection(PARTNER, OWNER, "SUSPENDED", NOON));

        assertThat(visibleIds()).doesNotContain(partnerEventId).contains(explorerEventId);
        assertThat(events.isHiddenByPartnerStatus(partnerEventId)).isTrue();
        assertThat(events.isHiddenByPartnerStatus(explorerEventId)).isFalse();
    }

    @Test
    @DisplayName("Reintegration : la sortie redevient visible sans republication")
    void reinstatedPartnerOfferComesBack() {
        PartnerStatusProjection projection = partners.save(
                new PartnerStatusProjection(PARTNER, OWNER, "SUSPENDED", NOON));
        assertThat(visibleIds()).doesNotContain(partnerEventId);

        projection.apply(OWNER, "APPROVED", NOON.plusSeconds(60));
        partners.save(projection);

        assertThat(visibleIds()).contains(partnerEventId);
    }

    @Test
    @DisplayName("Un dossier encore en examen masque deja ses sorties")
    void pendingPartnerOfferIsHidden() {
        partners.save(new PartnerStatusProjection(PARTNER, OWNER, "SUBMITTED", NOON));

        assertThat(visibleIds()).doesNotContain(partnerEventId);
    }

    private java.util.List<UUID> visibleIds() {
        return events.findVisibleUpcoming(EventStatus.PUBLISHED, EventVisibility.PUBLIC, NOON.minusSeconds(3600), null)
                .stream().map(Event::getId).toList();
    }

    private static Event event(String owner) {
        Event event = new Event();
        event.setTitle("Sortie de " + owner);
        event.setOwnerUserId(owner);
        event.setStatus(EventStatus.PUBLISHED);
        event.setVisibility(EventVisibility.PUBLIC);
        event.setStartAt(NOON.plusSeconds(86_400));
        event.setEndAt(NOON.plusSeconds(90_000));
        event.setCapacity(50);
        event.setRegisteredCount(0);
        event.setCreatedAt(NOON);
        event.setUpdatedAt(NOON);
        return event;
    }
}
