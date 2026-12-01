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
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.partner_service.application.port.DocumentStoragePort;
import com.yeyamo_mobile.api.partner_service.application.port.PartnerOutboxPort;
import com.yeyamo_mobile.api.partner_service.domain.model.BusinessType;
import com.yeyamo_mobile.api.partner_service.domain.model.Partner;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;
import com.yeyamo_mobile.api.partner_service.domain.port.PartnerDocumentRepository;
import com.yeyamo_mobile.api.partner_service.domain.port.PartnerRepository;

/**
 * Le cycle complet d'un dossier, et l'enveloppe des événements qu'il produit.
 *
 * <p>`PartnerStatusTransitionTests` couvre déjà la suspension et la réintégration. Ce
 * fichier couvre ce qui manquait : <strong>le refus avec motif suivi d'une nouvelle
 * soumission</strong>, le refus d'une décision sur un dossier qui n'est pas soumis, et
 * la <strong>clé</strong> de `partner.status_changed` — celle sur laquelle reposent les
 * cinq projections de statut.</p>
 */
class PartnerValidationCycleTests {

    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final PartnerOutboxPort outbox = mock(PartnerOutboxPort.class);
    private final PartnerService service = new PartnerService(partners, mock(PartnerDocumentRepository.class),
            mock(DocumentStoragePort.class), outbox, mock(DefaultKycPolicy.class), 8_388_608);

    // ---- 1. L'approbation ------------------------------------------------

    @Test
    @DisplayName("Approuver un dossier soumis le passe à APPROVED et date sa vérification")
    void approvingASubmittedDossier() {
        Partner partner = submitted();
        stub(partner);

        Partner approved = service.applyDecision(partner.getId(), PartnerStatus.APPROVED,
                "Dossier complet", 10, "req-1");

        assertThat(approved.getStatus()).isEqualTo(PartnerStatus.APPROVED);
        assertThat(approved.getVerifiedAt()).isNotNull();
        assertThat(approved.getStatusReason()).isEqualTo("Dossier complet");
    }

    @Test
    @DisplayName("L'approbation émet partner.approved ET partner.status_changed")
    void approvalEmitsBothEvents() {
        Partner partner = submitted();
        stub(partner);

        service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "ok", null, "req-1");

        // Les deux sont necessaires et portent des charges differentes :
        // `partner.approved` donne le role PARTNER dans auth-service,
        // `partner.status_changed` nourrit les cinq projections de statut.
        verify(outbox).append(eq("partner.approved"), eq(partner.getId()), anyString(), eq("req-1"), any());
        verify(outbox).append(eq("partner.status_changed"), eq(partner.getId()), anyString(), eq("req-1"), any());
    }

    @Test
    @DisplayName("La clé de partner.status_changed est l'identifiant du partenaire")
    void statusChangedIsKeyedOnThePartnerId() {
        Partner partner = submitted();
        UUID expectedKey = partner.getId();
        stub(partner);

        service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "ok", null, "req-1");

        ArgumentCaptor<UUID> key = ArgumentCaptor.forClass(UUID.class);
        verify(outbox).append(eq("partner.status_changed"), key.capture(), anyString(), eq("req-1"), any());
        // Cette cle est ce qui garantit l'ordre des changements d'un meme partenaire
        // dans la partition Kafka. Une cle differente -- l'identifiant du
        // proprietaire, par exemple -- laisserait deux decisions successives arriver
        // dans le desordre chez une projection.
        assertThat(key.getValue()).isEqualTo(expectedKey);
    }

    // ---- 2. Le refus, puis la correction ---------------------------------

    @Test
    @DisplayName("Un refus porte son motif, lisible par le partenaire")
    void rejectionCarriesItsReason() {
        Partner partner = submitted();
        stub(partner);

        Partner rejected = service.applyDecision(partner.getId(), PartnerStatus.REJECTED,
                "Pièce d'identité illisible", null, "req-2");

        assertThat(rejected.getStatus()).isEqualTo(PartnerStatus.REJECTED);
        assertThat(rejected.getStatusReason()).isEqualTo("Pièce d'identité illisible");
        assertThat(rejected.getVerifiedAt()).isNull();
    }

    @Test
    @DisplayName("REQUIRES_CHANGES autorise la correction du dossier, REJECTED ne l'autorise pas")
    void onlySomeRefusalsAllowACorrection() {
        Partner needsChanges = submitted();
        stub(needsChanges);
        service.applyDecision(needsChanges.getId(), PartnerStatus.REQUIRES_CHANGES, "Ajoutez le verso", null, "r");
        assertThat(needsChanges.canEditDocuments()).isTrue();

        Partner rejected = submitted();
        stub(rejected);
        service.applyDecision(rejected.getId(), PartnerStatus.REJECTED, "Activité non eligible", null, "r");
        // Volontaire : un refus definitif n'est pas une demande de correction.
        // Le mobile aligne cette regle -- EDITABLE = DRAFT, NEEDS_INFO,
        // REQUIRES_CHANGES (dossier.tsx:33).
        assertThat(rejected.canEditDocuments()).isFalse();
    }

    @Test
    @DisplayName("Après REQUIRES_CHANGES, une nouvelle soumission est possible et redevient décidable")
    void aCorrectedDossierCanBeSubmittedAgain() {
        Partner partner = submitted();
        stub(partner);
        service.applyDecision(partner.getId(), PartnerStatus.REQUIRES_CHANGES, "Ajoutez le verso", null, "r1");

        partner.submit();

        assertThat(partner.getStatus()).isEqualTo(PartnerStatus.SUBMITTED);
        Partner approved = service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "Corrigé", null, "r2");
        assertThat(approved.getStatus()).isEqualTo(PartnerStatus.APPROVED);
    }

    // ---- 3. Les décisions impossibles : erreur métier, pas 500 -----------

    @Test
    @DisplayName("Approuver un brouillon est refusé avec un message clair")
    void approvingADraftIsRefused() {
        Partner draft = Partner.create("owner-9", "Structure", BusinessType.COMPANY, "c@y.test");
        stub(draft);

        // « Partner is not reviewable » : le message metier que la console doit
        // afficher, et non une erreur interne.
        assertThatThrownBy(() -> service.applyDecision(draft.getId(), PartnerStatus.APPROVED, "ok", null, "r"))
            .hasMessageContaining("not reviewable");
    }

    @Test
    @DisplayName("Approuver deux fois est refusé : le dossier n'est plus décidable")
    void approvingTwiceIsRefused() {
        Partner partner = submitted();
        stub(partner);
        service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "ok", null, "r1");

        assertThatThrownBy(() -> service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "ok", null, "r2"))
            .hasMessageContaining("not reviewable");
    }

    @Test
    @DisplayName("Un dossier suspendu ne se re-décide pas : il se réintègre")
    void aSuspendedDossierIsNotReviewable() {
        Partner partner = submitted();
        stub(partner);
        service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "ok", null, "r1");
        service.suspend(partner.getId(), "Documents expirés", "staff-1", "r2");

        assertThatThrownBy(() -> service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "ok", null, "r3"))
            .hasMessageContaining("not reviewable");
    }

    // ---- 4. Le cycle complet, d'affilée ---------------------------------

    @Test
    @DisplayName("Cycle complet : refus, correction, approbation, suspension, réintégration")
    void theWholeCycle() {
        Partner partner = submitted();
        stub(partner);

        service.applyDecision(partner.getId(), PartnerStatus.REQUIRES_CHANGES, "Verso manquant", null, "c1");
        assertThat(partner.getStatus()).isEqualTo(PartnerStatus.REQUIRES_CHANGES);

        partner.submit();
        service.applyDecision(partner.getId(), PartnerStatus.APPROVED, "Corrigé", null, "c2");
        assertThat(partner.getStatus()).isEqualTo(PartnerStatus.APPROVED);
        assertThat(partner.isPublic()).isTrue();

        service.suspend(partner.getId(), "Signalement", "staff-1", "c3");
        assertThat(partner.getStatus()).isEqualTo(PartnerStatus.SUSPENDED);
        assertThat(partner.isPublic()).isFalse();

        Partner reinstated = service.reinstate(partner.getId(), "Signalement infondé", "staff-1", "c4");
        assertThat(reinstated.getStatus()).isEqualTo(PartnerStatus.APPROVED);
        assertThat(reinstated.isPublic()).isTrue();
        // `verifiedAt` est preserve : la reintegration ne redate pas la verification
        // du dossier, qui a bien eu lieu la premiere fois.
        assertThat(reinstated.getVerifiedAt()).isNotNull();

        // QUATRE changements de statut passent par le service -- REQUIRES_CHANGES,
        // APPROVED, suspension, reintegration -- donc quatre evenements pour les
        // projections. La nouvelle soumission, elle, est un appel direct au domaine
        // (`partner.submit()`) : elle n'emet rien par cette voie.
        ArgumentCaptor<Map<String, Object>> payloads = captor();
        verify(outbox, org.mockito.Mockito.times(4))
            .append(eq("partner.status_changed"), eq(partner.getId()), anyString(), anyString(), payloads.capture());
    }

    // ---- outils ----------------------------------------------------------

    private void stub(Partner partner) {
        when(partners.findById(partner.getId())).thenReturn(Optional.of(partner));
        when(partners.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static Partner submitted() {
        Partner partner = Partner.create("owner-1", "Structure", BusinessType.COMPANY, "c@y.test");
        partner.submit();
        return partner;
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> captor() {
        return ArgumentCaptor.forClass(Map.class);
    }
}
