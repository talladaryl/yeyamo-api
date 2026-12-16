package com.yeyamo_mobile.api.admin_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.yeyamo_mobile.api.admin_service.enums.ValidationStatus;
import com.yeyamo_mobile.api.admin_service.event.AdminOutboxEvent;
import com.yeyamo_mobile.api.admin_service.event.AdminOutboxPublisher;
import com.yeyamo_mobile.api.admin_service.event.AdminOutboxRepository;
import com.yeyamo_mobile.api.admin_service.models.PartnerValidation;
import com.yeyamo_mobile.api.admin_service.repository.PartnerValidationRepository;

/**
 * La decision KYC, de la requete de la console jusqu'a l'evenement publie (C6c 0.2).
 *
 * <p>Ce qui manquait. {@code ValidationSecurityTest} prouve <em>qui</em> a le droit de
 * decider, et {@code AdminDecisionContractTests} prouve que le service appelle la boite
 * d'envoi, mais avec une boite simulee et sans passer par HTTP. Aucun test ne prouvait
 * qu'une decision envoyee <strong>exactement comme la console l'envoie</strong> est
 * desserialisee, appliquee et suivie d'un evenement reellement ecrit.</p>
 *
 * <p>Le corps utilise ici est celui de {@code features/partners/api/partners-api.ts} :
 * {@code decision}, {@code reason} et {@code comment}, sans {@code riskScore}. C'est le
 * seul corps que la console produit ; c'est donc celui qui doit etre couvert.</p>
 *
 * <p>Pourquoi l'evenement compte autant. {@code partner.approved} traverse
 * {@code admin.events} jusqu'a partner-service, qui applique la decision puis publie a
 * son tour sur {@code partner-events} pour user-service et content-service. Sans la
 * ligne de la boite d'envoi, le dossier resterait a l'etat envoye et la console
 * annoncerait pourtant un succes.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PartnerDecisionFlowTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PartnerValidationRepository validations;

    @Autowired
    private AdminOutboxRepository outbox;

    /*
     * Le publieur tourne toutes les secondes et prend un verrou d'ecriture sur la table
     * de la boite d'envoi avant d'attendre Kafka cinq secondes. En suite complete, ce
     * verrou faisait echouer le nettoyage de ce test. Ce qui est verifie ici est la
     * LIGNE ecrite, pas son envoi : le publieur est donc remplace.
     */
    @MockitoBean
    private AdminOutboxPublisher publisher;

    @BeforeEach
    void reset() {
        outbox.deleteAll();
        validations.deleteAll();
    }

    private UUID submittedDossier() {
        PartnerValidation validation = new PartnerValidation();
        validation.setPartnerId(PARTNER);
        validation.setStatus(ValidationStatus.UNDER_REVIEW);
        return validations.save(validation).getId();
    }

    private AdminOutboxEvent onlyEvent() {
        List<AdminOutboxEvent> events = outbox.findAll();
        assertThat(events).hasSize(1);
        return events.get(0);
    }

    @Test
    @DisplayName("Approuver : 200, statut applique et partner.approved en boite d'envoi")
    void approvalIsAppliedAndPublished() throws Exception {
        UUID id = submittedDossier();

        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", id)
                .with(jwt().authorities(() -> "ROLE_ADMIN"))
                .contentType("application/json")
                .content("{\"decision\":\"APPROVED\",\"reason\":\"dossier complet\",\"comment\":\"dossier complet\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.partnerId").value(PARTNER.toString()));

        PartnerValidation saved = validations.findById(id).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ValidationStatus.APPROVED);
        assertThat(saved.getReviewComment()).isEqualTo("dossier complet");
        assertThat(saved.getValidatedBy()).isNotNull();
        assertThat(saved.getValidatedAt()).isNotNull();

        AdminOutboxEvent event = onlyEvent();
        assertThat(event.getEventType()).isEqualTo("partner.approved");
        assertThat(event.getPayload()).contains(PARTNER.toString());
        assertThat(event.getPayload()).contains("\"eventType\":\"partner.approved\"");
    }

    @Test
    @DisplayName("Refuser avec motif : 200, statut applique et partner.rejected en boite d'envoi")
    void rejectionIsAppliedAndPublished() throws Exception {
        UUID id = submittedDossier();

        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", id)
                .with(jwt().authorities(() -> "ROLE_ADMIN"))
                .contentType("application/json")
                .content("{\"decision\":\"REJECTED\",\"reason\":\"piece illisible\",\"comment\":\"piece illisible\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));

        assertThat(validations.findById(id).orElseThrow().getReviewComment()).isEqualTo("piece illisible");
        assertThat(onlyEvent().getEventType()).isEqualTo("partner.rejected");
    }

    /**
     * La console envoie CORRECTIONS_REQUIRED pour « demander des complements » et pour
     * « modifications requises » : les deux doivent etre acceptees et produire
     * l'evenement de corrections.
     */
    @Test
    @DisplayName("Demander des complements : CORRECTIONS_REQUIRED devient partner.requires_changes")
    void correctionsRequiredIsPublished() throws Exception {
        UUID id = submittedDossier();

        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", id)
                .with(jwt().authorities(() -> "ROLE_ADMIN"))
                .contentType("application/json")
                .content("{\"decision\":\"CORRECTIONS_REQUIRED\",\"reason\":\"verso manquant\",\"comment\":\"verso manquant\"}"))
            .andExpect(status().isOk());

        assertThat(onlyEvent().getEventType()).isEqualTo("partner.requires_changes");
    }

    /**
     * Mise en examen : aucune decision n'est prise, donc `validated_by` reste nul. La
     * boite d'envoi doit l'accepter — elle appelait {@code validatedBy.toString()} sans
     * garde, ce qui transformait cette decision en 500.
     */
    @Test
    @DisplayName("Mettre en examen : 200 et partner.under_review, sans decideur enregistre")
    void underReviewDoesNotRequireAnApprover() throws Exception {
        UUID id = submittedDossier();

        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", id)
                .with(jwt().authorities(() -> "ROLE_ADMIN"))
                .contentType("application/json")
                .content("{\"decision\":\"UNDER_REVIEW\",\"reason\":\"examen en cours\",\"comment\":\"examen en cours\"}"))
            .andExpect(status().isOk());

        assertThat(validations.findById(id).orElseThrow().getValidatedBy()).isNull();
        assertThat(onlyEvent().getEventType()).isEqualTo("partner.under_review");
    }

    @Test
    @DisplayName("Dossier inconnu : 404, pas de 500 et aucun evenement")
    void unknownDossierIsNotFound() throws Exception {
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", UUID.randomUUID())
                .with(jwt().authorities(() -> "ROLE_ADMIN"))
                .contentType("application/json")
                .content("{\"decision\":\"APPROVED\",\"reason\":\"ok\",\"comment\":\"ok\"}"))
            .andExpect(status().isNotFound());

        assertThat(outbox.findAll()).isEmpty();
    }
}
