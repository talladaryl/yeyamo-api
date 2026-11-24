package com.yeyamo_mobile.api.event_service.partner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.event_service.exception.ApiException;

/**
 * Le statut du partenaire, projete depuis {@code partner.status_changed}, decide seul
 * de ce qu'un partenaire peut ecrire.
 */
class PartnerStatusProjectionTests {

    private static final UUID PARTNER = UUID.fromString("11111111-1111-4111-8111-111111111111");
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
        assertThat(existing.getStatus()).isEqualTo("SUSPENDED");
        assertThat(existing.isApproved()).isFalse();
    }

    @Test
    @DisplayName("Un autre type d'evenement partenaire n'entre pas dans la projection")
    void otherPartnerEventsAreIgnored() throws Exception {
        consumer.consume("""
                {"eventId":"%s","eventType":"partner.updated","occurredAt":"%s",
                 "payload":{"partnerId":"%s","ownerUserId":"owner-1","status":"APPROVED"}}"""
                .formatted(UUID.randomUUID(), NOON, PARTNER));

        verify(partners, never()).save(any());
    }

    // ----------------------------------------------------------------- garde

    @Test
    @DisplayName("Un partenaire approuve peut ecrire")
    void approvedPartnerMayWrite() {
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.of(projection("APPROVED", NOON)));

        guard.requireWritable(partner("owner-1"));
    }

    @Test
    @DisplayName("Un partenaire suspendu ne peut plus ecrire, et le statut est dans l'erreur")
    void suspendedPartnerCannotWrite() {
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.of(projection("SUSPENDED", NOON)));

        assertThatThrownBy(() -> guard.requireWritable(partner("owner-1")))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException failure = (ApiException) thrown;
                    assertThat(failure.getCode()).isEqualTo("PARTNER_NOT_APPROVED");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(failure.getDetails()).isEqualTo(Map.of("status", "SUSPENDED"));
                });
    }

    @Test
    @DisplayName("Un partenaire absent de la projection est refuse : ferme par defaut")
    void unknownPartnerIsRefused() {
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireWritable(partner("owner-1")))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).getDetails())
                        .isEqualTo(Map.of("status", "UNKNOWN")));
    }

    @Test
    @DisplayName("Un explorateur sans role partenaire n'est pas concerne")
    void explorerIsNotAffected() {
        guard.requireWritable(new UsernamePasswordAuthenticationToken("explorer-1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));

        verify(partners, never()).findByOwnerUserId("explorer-1");
    }

    @Test
    @DisplayName("Un administrateur n'est pas soumis au controle de statut")
    void administratorIsNotAffected() {
        guard.requireWritable(new UsernamePasswordAuthenticationToken("staff-1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_PARTNER"))));

        verify(partners, never()).findByOwnerUserId("staff-1");
    }

    // ---------------------------------------------------------------- outils

    private static Authentication partner(String owner) {
        return new UsernamePasswordAuthenticationToken(owner, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_PARTNER")));
    }

    private static PartnerStatusProjection projection(String status, Instant at) {
        return new PartnerStatusProjection(PARTNER, "owner-1", status, at);
    }

    private static String statusEvent(String status, Instant occurredAt) {
        return """
                {"eventId":"%s","eventType":"partner.status_changed","occurredAt":"%s",
                 "payload":{"partnerId":"%s","ownerUserId":"owner-1","status":"%s",
                            "previousStatus":"APPROVED","reason":"Motif de test","occurredAt":"%s"}}"""
                .formatted(UUID.randomUUID(), occurredAt, PARTNER, status, occurredAt);
    }
}
