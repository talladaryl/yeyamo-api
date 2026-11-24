package com.yeyamo_mobile.api.catalog_service.partner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Le statut du partenaire, projete depuis {@code partner.status_changed}, decide seul
 * de ce qu'un partenaire peut ecrire et de ce qui peut encore lui etre achete.
 */
class PartnerStatusProjectionTests {

    private static final UUID PARTNER = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Instant NOON = Instant.parse("2026-11-19T12:00:00Z");

    private final PartnerStatusProjectionRepository partners = mock(PartnerStatusProjectionRepository.class);
    private final PartnerStatusConsumer consumer = new PartnerStatusConsumer(new ObjectMapper(), partners);
    private final PartnerStatusGuard guard = new PartnerStatusGuard(partners);

    // ------------------------------------------------------------ projection

    @Test
    @DisplayName("Un partenaire inconnu entre dans la projection avec son statut")
    void firstEventCreatesTheProjection() throws Exception {
        when(partners.findById(PARTNER)).thenReturn(Optional.empty());

        consumer.consume(statusEvent("APPROVED", NOON));

        ArgumentCaptor<PartnerStatusProjection> saved = ArgumentCaptor.forClass(PartnerStatusProjection.class);
        verify(partners).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("APPROVED");
        assertThat(saved.getValue().getLastEventAt()).isEqualTo(NOON);
    }

    @Test
    @DisplayName("Un evenement rejoue ne change rien")
    void replayedEventIsIgnored() throws Exception {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("APPROVED", NOON)));

        consumer.consume(statusEvent("SUSPENDED", NOON));

        verify(partners, never()).save(any());
    }

    @Test
    @DisplayName("Un evenement plus ancien que le dernier applique est ignore")
    void staleEventIsIgnored() throws Exception {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("SUSPENDED", NOON)));

        consumer.consume(statusEvent("APPROVED", NOON.minusSeconds(60)));

        verify(partners, never()).save(any());
    }

    @Test
    @DisplayName("Un evenement plus recent remplace le statut")
    void newerEventIsApplied() throws Exception {
        PartnerStatusProjection existing = projection("APPROVED", NOON);
        when(partners.findById(PARTNER)).thenReturn(Optional.of(existing));

        consumer.consume(statusEvent("SUSPENDED", NOON.plusSeconds(60)));

        verify(partners).save(existing);
        assertThat(existing.isApproved()).isFalse();
    }

    @Test
    @DisplayName("Un autre type d'evenement partenaire n'entre pas dans la projection")
    void otherPartnerEventsAreIgnored() throws Exception {
        consumer.consume("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"partner.updated\",\"occurredAt\":\"" + NOON
                + "\",\"payload\":{\"partnerId\":\"" + PARTNER
                + "\",\"ownerUserId\":\"owner-1\",\"status\":\"APPROVED\"}}");

        verify(partners, never()).save(any());
    }

    // ----------------------------------------------------- garde d'ecriture

    @Test
    @DisplayName("Un partenaire approuve peut ecrire")
    void approvedPartnerMayWrite() {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("APPROVED", NOON)));
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.of(projection("APPROVED", NOON)));

        guard.requireWritablePartner(PARTNER);
        guard.requireWritable("owner-1");
    }

    @Test
    @DisplayName("Un partenaire suspendu ne peut plus ecrire, et le statut est dans l'erreur")
    void suspendedPartnerCannotWrite() {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("SUSPENDED", NOON)));

        assertThatThrownBy(() -> guard.requireWritablePartner(PARTNER))
                .isInstanceOf(PartnerStatusException.class)
                .satisfies(thrown -> {
                    PartnerStatusException failure = (PartnerStatusException) thrown;
                    assertThat(failure.getCode()).isEqualTo("PARTNER_NOT_APPROVED");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(failure.getDetails()).isEqualTo(Map.of("status", "SUSPENDED"));
                });
    }

    @Test
    @DisplayName("Un dossier encore en examen ne peut pas ecrire non plus")
    void pendingPartnerCannotWrite() {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("SUBMITTED", NOON)));

        assertThatThrownBy(() -> guard.requireWritablePartner(PARTNER))
                .isInstanceOf(PartnerStatusException.class);
    }

    @Test
    @DisplayName("Un partenaire absent de la projection est refuse : ferme par defaut")
    void unknownPartnerIsRefused() {
        when(partners.findById(PARTNER)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireWritablePartner(PARTNER))
                .isInstanceOf(PartnerStatusException.class)
                .satisfies(thrown -> assertThat(((PartnerStatusException) thrown).getDetails())
                        .isEqualTo(Map.of("status", "UNKNOWN")));
    }

    // ---------------------------------------------------------- garde d'achat

    @Test
    @DisplayName("Aucun nouvel achat chez un partenaire suspendu")
    void purchaseIsRefusedForASuspendedPartner() {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("SUSPENDED", NOON)));

        assertThatThrownBy(() -> guard.requireSellable(PARTNER))
                .isInstanceOf(PartnerStatusException.class)
                .satisfies(thrown -> {
                    PartnerStatusException failure = (PartnerStatusException) thrown;
                    assertThat(failure.getCode()).isEqualTo("PARTNER_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
    }

    @Test
    @DisplayName("L'achat reste possible chez un partenaire approuve")
    void purchaseIsAllowedForAnApprovedPartner() {
        when(partners.findById(PARTNER)).thenReturn(Optional.of(projection("APPROVED", NOON)));

        guard.requireSellable(PARTNER);
        assertThat(guard.isApproved(PARTNER)).isTrue();
    }

    @Test
    @DisplayName("Le partenaire garde la lecture de ses donnees quel que soit son statut")
    void ownerCanStillBeRead() {
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.of(projection("SUSPENDED", NOON)));

        assertThat(guard.byOwner("owner-1")).isPresent();
        assertThat(guard.byOwner("owner-1").orElseThrow().getStatus()).isEqualTo("SUSPENDED");
    }

    // ---------------------------------------------------------------- outils

    private static PartnerStatusProjection projection(String status, Instant at) {
        return new PartnerStatusProjection(PARTNER, "owner-1", status, at);
    }

    private static String statusEvent(String status, Instant occurredAt) {
        return "{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"partner.status_changed\",\"occurredAt\":\"" + occurredAt
                + "\",\"payload\":{\"partnerId\":\"" + PARTNER
                + "\",\"ownerUserId\":\"owner-1\",\"status\":\"" + status
                + "\",\"previousStatus\":\"APPROVED\",\"reason\":\"Motif de test\",\"occurredAt\":\""
                + occurredAt + "\"}}";
    }
}
