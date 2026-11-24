package com.yeyamo_mobile.api.partner_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.partner_service.application.port.DocumentStoragePort;
import com.yeyamo_mobile.api.partner_service.application.port.PartnerOutboxPort;
import com.yeyamo_mobile.api.partner_service.domain.model.BusinessType;
import com.yeyamo_mobile.api.partner_service.domain.model.Partner;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;
import com.yeyamo_mobile.api.partner_service.domain.port.PartnerDocumentRepository;
import com.yeyamo_mobile.api.partner_service.domain.port.PartnerRepository;

/**
 * Suspension et reintegration : le statut est la seule barriere, et chaque changement
 * sort sur {@code partner.status_changed} pour les projections des autres services.
 */
class PartnerStatusTransitionTests {

    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final PartnerOutboxPort outbox = mock(PartnerOutboxPort.class);
    private final PartnerService service = new PartnerService(partners, mock(PartnerDocumentRepository.class),
            mock(DocumentStoragePort.class), outbox, mock(DefaultKycPolicy.class), 8_388_608);

    @Test
    @DisplayName("Un partenaire approuve peut etre suspendu, avec motif")
    void approvedPartnerCanBeSuspended() {
        Partner partner = approved();
        when(partners.findById(partner.getId())).thenReturn(Optional.of(partner));
        when(partners.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Partner suspended = service.suspend(partner.getId(), "Documents expires", "staff-1", "req-1");

        assertThat(suspended.getStatus()).isEqualTo(PartnerStatus.SUSPENDED);
        assertThat(suspended.getStatusReason()).isEqualTo("Documents expires");
        assertThat(suspended.getStatusChangedAt()).isNotNull();
    }

    @Test
    @DisplayName("Le role n'est pas touche : seul le statut change")
    void suspensionPublishesTheStatusChange() {
        Partner partner = approved();
        when(partners.findById(partner.getId())).thenReturn(Optional.of(partner));
        when(partners.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.suspend(partner.getId(), "Documents expires", "staff-1", "req-1");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq("partner.status_changed"), eq(partner.getId()), eq("staff-1"), eq("req-1"),
                payload.capture());
        assertThat(payload.getValue())
                .containsEntry("status", "SUSPENDED")
                .containsEntry("previousStatus", "APPROVED")
                .containsEntry("reason", "Documents expires")
                .containsEntry("ownerUserId", "owner-1");
        assertThat(payload.getValue().get("occurredAt")).isNotNull();

        // La notification part aussi, sur son propre type d'evenement.
        verify(outbox).append(eq("partner.suspended"), eq(partner.getId()), eq("staff-1"), eq("req-1"), any());
    }

    @Test
    @DisplayName("Un partenaire suspendu est reintegre et redevient approuve")
    void suspendedPartnerCanBeReinstated() {
        Partner partner = approved();
        partner.suspend("Documents expires");
        when(partners.findById(partner.getId())).thenReturn(Optional.of(partner));
        when(partners.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Partner reinstated = service.reinstate(partner.getId(), "Dossier regularise", "staff-1", "req-2");

        assertThat(reinstated.getStatus()).isEqualTo(PartnerStatus.APPROVED);
        assertThat(reinstated.getStatusReason()).isEqualTo("Dossier regularise");
        verify(outbox).append(eq("partner.reinstated"), eq(partner.getId()), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Toute autre transition est refusee")
    void otherTransitionsAreRefused() {
        Partner draft = Partner.create("owner-2", "Structure", BusinessType.COMPANY, "c@y.test");
        when(partners.findById(draft.getId())).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.suspend(draft.getId(), "Motif", "staff-1", "req-3"))
                .isInstanceOf(PartnerException.class)
                .satisfies(thrown -> {
                    PartnerException failure = (PartnerException) thrown;
                    assertThat(failure.getCode()).isEqualTo("PARTNER_STATUS_TRANSITION_INVALID");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });

        assertThatThrownBy(() -> service.reinstate(draft.getId(), "Motif", "staff-1", "req-4"))
                .isInstanceOf(PartnerException.class)
                .satisfies(thrown -> assertThat(((PartnerException) thrown).getCode())
                        .isEqualTo("PARTNER_STATUS_TRANSITION_INVALID"));
    }

    @Test
    @DisplayName("Le motif est obligatoire")
    void reasonIsRequired() {
        Partner partner = approved();
        when(partners.findById(partner.getId())).thenReturn(Optional.of(partner));

        assertThatThrownBy(() -> service.suspend(partner.getId(), "   ", "staff-1", "req-5"))
                .isInstanceOf(PartnerException.class)
                .satisfies(thrown -> {
                    PartnerException failure = (PartnerException) thrown;
                    assertThat(failure.getCode()).isEqualTo("PARTNER_STATUS_REASON_REQUIRED");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    @DisplayName("Une decision d'examen publie aussi le changement de statut")
    void reviewDecisionAlsoPublishesTheStatusChange() {
        Partner partner = Partner.create("owner-1", "Structure", BusinessType.COMPANY, "c@y.test");
        partner.submit();
        when(partners.findById(partner.getId())).thenReturn(Optional.of(partner));
        when(partners.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "Dossier complet", 10, "req-6");

        verify(outbox).append(eq("partner.approved"), eq(partner.getId()), eq("admin-service"), eq("req-6"), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq("partner.status_changed"), eq(partner.getId()), eq("admin-service"), eq("req-6"),
                payload.capture());
        assertThat(payload.getValue())
                .containsEntry("status", "APPROVED")
                .containsEntry("previousStatus", "SUBMITTED");
    }

    private static Partner approved() {
        Partner partner = Partner.create("owner-1", "Structure", BusinessType.COMPANY, "c@y.test");
        partner.submit();
        partner.review(PartnerStatus.APPROVED, "Dossier complet", 10);
        return partner;
    }
}
