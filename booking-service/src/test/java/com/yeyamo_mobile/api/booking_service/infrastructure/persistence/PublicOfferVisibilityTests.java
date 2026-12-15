package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.booking_service.domain.ActivityType;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusProjection;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusProjectionRepository;

/**
 * Ce que l'explorateur voit, vérifié sur une vraie base.
 *
 * <p>La règle de P3 — rien d'un partenaire non approuvé — est écrite
 * <strong>dans la requête</strong>, pas après coup. Un test qui simule le dépôt ne
 * prouverait donc rien : celui-ci exécute le JPQL sur H2, schéma généré par Hibernate
 * (les migrations de ce service ne sont pas rejouables sur H2, voir
 * {@code MigrationPortabilityTest}).</p>
 */
@SpringBootTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Transactional
/*
 * C7 1.3. Deux methodes au lieu d'un filtre `(:kind is null or ...)` : un enum nul
 * arrive sans type a PostgreSQL, qui refuse alors la requete entiere (42P18) --
 * le meme defaut que la liste d'administration des partenaires. Les appels sans
 * filtre passent par `findPublishedWithOpenSlots`, ceux avec filtre par
 * `findPublishedWithOpenSlotsOfKind`. Les resultats attendus ne changent pas.
 */
class PublicOfferVisibilityTests {

    @Autowired private BookableOfferRepository offers;
    @Autowired private ActivitySlotRepository slots;
    @Autowired private PartnerStatusProjectionRepository partners;

    @Test
    @DisplayName("Une offre publiée d'un partenaire approuvé, avec un créneau ouvert, est visible")
    void approvedPartnerOfferIsVisible() {
        BookableOfferEntity offer = publishedOffer("owner-approved");
        partners.save(new PartnerStatusProjection(UUID.randomUUID(), "owner-approved", "APPROVED", Instant.now()));
        openSlot(offer);

        var page = offers.findPublishedWithOpenSlots(OfferStatus.PUBLISHED, Instant.now(),
                PageRequest.of(0, 20));

        assertThat(page.getContent()).extracting(BookableOfferEntity::getId).containsExactly(offer.getId());
    }

    @Test
    @DisplayName("Les offres d'un partenaire suspendu disparaissent de la lecture publique")
    void suspendedPartnerOfferIsHidden() {
        BookableOfferEntity offer = publishedOffer("owner-suspended");
        partners.save(new PartnerStatusProjection(UUID.randomUUID(), "owner-suspended", "SUSPENDED", Instant.now()));
        openSlot(offer);

        var page = offers.findPublishedWithOpenSlots(OfferStatus.PUBLISHED, Instant.now(),
                PageRequest.of(0, 20));

        assertThat(page.getContent()).isEmpty();
        // Et le detail non plus : la meme exclusion y est ecrite.
        assertThat(offers.findVisibleById(offer.getId(), OfferStatus.PUBLISHED)).isEmpty();
    }

    @Test
    @DisplayName("Une offre sans créneau ouvert à venir n'apparaît pas")
    void offerWithoutOpenSlotIsHidden() {
        BookableOfferEntity offer = publishedOffer("owner-no-slot");
        partners.save(new PartnerStatusProjection(UUID.randomUUID(), "owner-no-slot", "APPROVED", Instant.now()));
        // Un creneau ferme ne compte pas.
        ActivitySlotEntity closed = slot(offer);
        closed.close();
        slots.save(closed);

        var page = offers.findPublishedWithOpenSlots(OfferStatus.PUBLISHED, Instant.now(),
                PageRequest.of(0, 20));

        assertThat(page.getContent()).isEmpty();
    }

    @Test
    @DisplayName("Un créneau complet ne rend pas l'offre visible")
    void fullSlotDoesNotMakeTheOfferVisible() {
        BookableOfferEntity offer = publishedOffer("owner-full");
        partners.save(new PartnerStatusProjection(UUID.randomUUID(), "owner-full", "APPROVED", Instant.now()));
        ActivitySlotEntity full = slot(offer);
        full.reserve(full.getCapacity());
        slots.save(full);

        assertThat(offers.findPublishedWithOpenSlots(OfferStatus.PUBLISHED, Instant.now(),
                PageRequest.of(0, 20)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("Un brouillon n'est jamais public")
    void draftIsNeverPublic() {
        BookableOfferEntity draft = BookableOfferEntity.draft(UUID.randomUUID(), "owner-draft",
                OfferKind.ACTIVITY, "Visite du marche", null, new BigDecimal("2500"), null, null, null, null,
                "XAF", "CM");
        offers.save(draft);
        partners.save(new PartnerStatusProjection(UUID.randomUUID(), "owner-draft", "APPROVED", Instant.now()));
        openSlot(draft);

        assertThat(offers.findPublishedWithOpenSlots(OfferStatus.PUBLISHED, Instant.now(),
                PageRequest.of(0, 20)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("Le filtre par type ne rend que les offres de ce type")
    void kindFilterApplies() {
        BookableOfferEntity activity = publishedOffer("owner-kind");
        partners.save(new PartnerStatusProjection(UUID.randomUUID(), "owner-kind", "APPROVED", Instant.now()));
        openSlot(activity);

        assertThat(offers.findPublishedWithOpenSlotsOfKind(OfferStatus.PUBLISHED, OfferKind.ACTIVITY, Instant.now(),
                PageRequest.of(0, 20)).getContent()).hasSize(1);
        assertThat(offers.findPublishedWithOpenSlotsOfKind(OfferStatus.PUBLISHED, OfferKind.TABLE, Instant.now(),
                PageRequest.of(0, 20)).getContent()).isEmpty();
    }

    private BookableOfferEntity publishedOffer(String owner) {
        BookableOfferEntity offer = BookableOfferEntity.draft(UUID.randomUUID(), owner, OfferKind.ACTIVITY,
                "Visite du marche", null, new BigDecimal("2500"), null, null, null, null, "XAF", "CM");
        offer.publish();
        return offers.save(offer);
    }

    private void openSlot(BookableOfferEntity offer) {
        slots.save(slot(offer));
    }

    private ActivitySlotEntity slot(BookableOfferEntity offer) {
        ActivitySlotEntity slot = ActivitySlotEntity.create(offer.getId().toString(), ActivityType.ACTIVITY,
                offer.getOwnerUserId(), Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600),
                10, true, new BigDecimal("2500.00"), "XAF", "CM", null);
        slot.attachOffer(offer.getId());
        return slot;
    }
}
