package com.yeyamo_mobile.api.partner_service.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.partner_service.application.PartnerService;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.PartnerValidationHistoryEntity;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.PartnerValidationHistoryRepository;

/**
 * Le maillon central de la validation d'un partenaire (C6c 0.2).
 *
 * <p>La decision prise dans la console ne touche pas partner-service par HTTP : elle
 * part d'admin-service sur {@code admin.events}, et ce consommateur est le seul endroit
 * ou elle devient un changement d'etat. C'est lui qui declenche ensuite
 * {@code partner.approved} sur {@code partner-events}, l'evenement que lisent
 * user-service (role PARTNER, garde de creation) et content-service (badge certifie).</p>
 *
 * <p>Ce maillon n'avait aucun test : {@code AdminDecisionContractTests} s'arrete a la
 * boite d'envoi d'admin-service et {@code PartnerApprovalContractTests} commence a
 * {@code applyDecision}. Entre les deux, le format du message n'etait verifie nulle
 * part. Le JSON utilise ici est celui que produit
 * {@code AdminEventOutbox.partnerDecision} : meme enveloppe, memes champs.</p>
 */
class PartnerDecisionConsumerTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID EVENT = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ADMIN = UUID.fromString("66666666-6666-4666-8666-666666666666");

    private PartnerService service;
    private PartnerProcessedEventRepository processed;
    private PartnerValidationHistoryRepository history;
    private PartnerDecisionConsumer consumer;

    @BeforeEach
    void setUp() {
        service = mock(PartnerService.class);
        processed = mock(PartnerProcessedEventRepository.class);
        history = mock(PartnerValidationHistoryRepository.class);
        consumer = new PartnerDecisionConsumer(new ObjectMapper(), service, processed, history);
        when(processed.existsById(any(UUID.class))).thenReturn(false);
    }

    /** L'enveloppe exacte d'admin-service, avec le meme ordre de champs. */
    private static String adminEvent(String type, UUID eventId) {
        return """
            {"eventId":"%s","eventType":"%s","eventVersion":1,\
            "occurredAt":"2026-12-15T10:00:00Z","producer":"admin-service",\
            "correlationId":"req-kyc","actorId":"%s",\
            "payload":{"partnerId":"%s","validationId":"77777777-7777-4777-8777-777777777777",\
            "reviewComment":"dossier complet","riskScore":5,"validatedBy":"%s"}}"""
            .formatted(eventId, type, ADMIN, PARTNER, ADMIN);
    }

    @Test
    @DisplayName("partner.approved applique l'approbation et laisse une trace d'historique")
    void approvalIsApplied() throws Exception {
        consumer.consume(adminEvent("partner.approved", EVENT));

        verify(service).applyDecision(PARTNER, PartnerStatus.APPROVED, "dossier complet", 5, "req-kyc");

        ArgumentCaptor<PartnerValidationHistoryEntity> entry = ArgumentCaptor.forClass(PartnerValidationHistoryEntity.class);
        verify(history).save(entry.capture());
        assertThat(entry.getValue().getPartnerId()).isEqualTo(PARTNER);
        assertThat(entry.getValue().getDecision()).isEqualTo("APPROVED");
        assertThat(entry.getValue().getActorId()).isEqualTo(ADMIN.toString());
        assertThat(entry.getValue().getCorrelationId()).isEqualTo("req-kyc");

        verify(processed).save(any(PartnerProcessedEvent.class));
    }

    @Test
    @DisplayName("partner.rejected applique le refus avec son motif")
    void rejectionIsApplied() throws Exception {
        consumer.consume(adminEvent("partner.rejected", EVENT));

        verify(service).applyDecision(PARTNER, PartnerStatus.REJECTED, "dossier complet", 5, "req-kyc");
    }

    @Test
    @DisplayName("partner.requires_changes demande des corrections")
    void correctionsAreApplied() throws Exception {
        consumer.consume(adminEvent("partner.requires_changes", EVENT));

        verify(service).applyDecision(PARTNER, PartnerStatus.REQUIRES_CHANGES, "dossier complet", 5, "req-kyc");
    }

    @Test
    @DisplayName("Le meme evenement livre deux fois n'est applique qu'une fois")
    void replayIsIgnored() throws Exception {
        when(processed.existsById(EVENT)).thenReturn(false, true);

        consumer.consume(adminEvent("partner.approved", EVENT));
        consumer.consume(adminEvent("partner.approved", EVENT));

        verify(service, times(1)).applyDecision(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Un evenement d'un autre domaine est ignore sans erreur")
    void unrelatedEventIsIgnored() throws Exception {
        consumer.consume(adminEvent("place.approved", EVENT));

        verify(service, never()).applyDecision(any(), any(), any(), any(), any());
        verify(processed, never()).save(any(PartnerProcessedEvent.class));
    }
}
