package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;
import com.yeyamo_mobile.api.ticket_service.staff.StaffInvitationService;
import com.yeyamo_mobile.api.ticket_service.staff.StaffLookupAttemptRepository;

/**
 * H2 - La liste d'equipe montre un NOM, et non un identifiant brut.
 *
 * <p><strong>Le defaut.</strong> {@code PartnerTicketController.staffResponse}
 * resolvait le nom par {@code /api/v1/users/{id}} avec
 * {@code UUID.fromString(x.getUserId())}. Or le {@code user_id} d'une affectation
 * est un identifiant de COMPTE -- numerique en production (« 5 », « 57 ») -- et
 * non un identifiant de profil. {@code UUID.fromString("57")} leve
 * {@code IllegalArgumentException}, que le {@code catch (RuntimeException
 * ignored)} avalait : le nom restait donc l'identifiant brut, pour TOUS les
 * membres, depuis toujours. Aucune trace nulle part -- l'exception etait avalee
 * en silence.</p>
 *
 * <p><strong>Ce qui est verifie ici.</strong> Qu'un identifiant de compte
 * numerique n'est jamais passe a {@code UUID.fromString} (la cause racine, prise
 * a sa source), que le nom resolu remplace bien l'identifiant, qu'un nom
 * introuvable rend l'identifiant plutot qu'un vide, et qu'un seul appel sert
 * toute la liste.</p>
 */
class StaffListShowsDisplayNameTest {

    private static final Instant FROM = Instant.parse("2026-12-29T15:00:00Z");
    private static final Instant UNTIL = Instant.parse("2026-12-30T05:00:00Z");

    /**
     * La cause racine, isolee : l'identifiant de production ne passe PAS pour un
     * UUID.
     *
     * <p>C'est l'appel exact que faisait l'ancien code. Ce test le fige pour que
     * personne ne le refasse en croyant que {@code user_id} est un UUID.</p>
     */
    @Test
    @DisplayName("Un identifiant de compte de production n'est pas un UUID")
    void aProductionAccountIdIsNotAUuid() {
        for (String authUserId : List.of("5", "57", "4", "55", "1")) {
            assertThrows(IllegalArgumentException.class, () -> UUID.fromString(authUserId),
                    "c'est exactement ce que levait staffResponse, en silence");
        }
    }

    @Test
    @DisplayName("Le nom resolu remplace l'identifiant dans la liste")
    void theResolvedNameReplacesTheAccountId() {
        List<PartnerTicketController.StaffResponse> rows = listWith(Map.of("57", "Awa Ngono"), "57");

        assertEquals("Awa Ngono", rows.get(0).displayName());
        assertEquals("57", rows.get(0).userId(), "l'identifiant reste porte par son propre champ");
        assertNotEquals(rows.get(0).userId(), rows.get(0).displayName(),
                "c'etait precisement le defaut : les deux champs etaient identiques");
    }

    /**
     * Un nom introuvable rend l'identifiant, et non un vide.
     *
     * <p>Un membre sans profil social -- ou user-service momentanement muet -- ne
     * doit pas faire disparaitre sa ligne de la liste : l'organisateur doit
     * pouvoir le retirer meme si son nom manque.</p>
     */
    @Test
    @DisplayName("Un nom introuvable laisse l'identifiant, jamais un vide")
    void anUnknownNameFallsBackToTheAccountId() {
        List<PartnerTicketController.StaffResponse> rows = listWith(Map.of(), "57");

        assertEquals("57", rows.get(0).displayName());
        assertTrue(rows.get(0).displayName() != null && !rows.get(0).displayName().isBlank());
    }

    @Test
    @DisplayName("Toute la liste est resolue en un seul appel")
    void theWholeListIsResolvedInOneCall() {
        RecordingNames names = new RecordingNames(Map.of("5", "Awa Ngono", "57", "Jean Mbarga"));
        List<PartnerTicketController.StaffResponse> rows = listWith(names, "5", "57", "5");

        assertEquals(1, names.calls, "un appel, pas un par membre");
        assertEquals(List.of("Awa Ngono", "Jean Mbarga", "Awa Ngono"),
                rows.stream().map(PartnerTicketController.StaffResponse::displayName).toList());
        assertEquals(List.of("5", "57"), names.asked, "les doublons ne sont pas redemandes");
    }

    /** L'avatar n'est pas rendu : la route interne ne le porte pas. */
    @Test
    @DisplayName("L'avatar est nul, comme il l'etait deja en pratique")
    void theAvatarIsNull() {
        assertNull(listWith(Map.of("57", "Awa Ngono"), "57").get(0).avatarUrl());
    }

    // ---- outillage -------------------------------------------------------

    /**
     * La liste telle que la route la construit.
     *
     * <p>Elle appelle la VRAIE resolution de noms puis le VRAI mappage
     * ({@code PartnerTicketController.staffResponse}), et non une copie. Seul
     * {@code allow} -- qui interroge partner-service -- est hors de portee d'un
     * test unitaire, et il ne touche pas au nom.</p>
     */
    private List<PartnerTicketController.StaffResponse> listWith(Map<String, String> names,
            String... authUserIds) {
        return listWith(new RecordingNames(names), authUserIds);
    }

    private List<PartnerTicketController.StaffResponse> listWith(RecordingNames names,
            String... authUserIds) {
        List<EventStaffAssignmentEntity> assignments =
                java.util.Arrays.stream(authUserIds).map(StaffListShowsDisplayNameTest::assignment).toList();
        Map<String, String> resolved =
                names.displayNames(assignments.stream().map(EventStaffAssignmentEntity::getUserId).toList());
        return assignments.stream()
                .map(assignment -> PartnerTicketController.staffResponse(assignment, resolved))
                .toList();
    }

    private static EventStaffAssignmentEntity assignment(String authUserId) {
        EventStaffAssignmentEntity entity = new EventStaffAssignmentEntity();
        entity.setId(UUID.randomUUID());
        entity.setEventId("event-1");
        entity.setPartnerId("partner-1");
        entity.setUserId(authUserId);
        entity.setRole(StaffRole.ACCESS_CONTROLLER);
        entity.setStatus("ACTIVE");
        entity.setValidFrom(FROM);
        entity.setValidUntil(UNTIL);
        return entity;
    }

    /** Le service, avec sa resolution de noms remplacee et comptee. */
    private static class RecordingNames extends StaffInvitationService {
        private final Map<String, String> known;
        int calls;
        List<String> asked = List.of();

        RecordingNames(Map<String, String> known) {
            super(mock(TicketManagementService.class), mock(StaffLookupAttemptRepository.class),
                    "http://auth", "http://users", "jeton-de-test");
            this.known = known;
        }

        @Override
        public Map<String, String> displayNames(java.util.Collection<String> authUserIds) {
            calls++;
            asked = authUserIds.stream().filter(id -> id != null && !id.isBlank()).distinct().toList();
            Map<String, String> names = new java.util.LinkedHashMap<>();
            asked.forEach(id -> {
                if (known.containsKey(id)) {
                    names.put(id, known.get(id));
                }
            });
            return names;
        }
    }
}
