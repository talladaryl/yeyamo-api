package com.yeyamo_mobile.api.auth_service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.enums.LabelRole;
import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.JwtService;

import io.jsonwebtoken.Jwts;

/**
 * CP 3.0 — le role {@code PARTNER}, de la decision jusqu'au jeton.
 *
 * <p>Constat : avec un compte partenaire APPROUVE, le mobile perdait son espace
 * de creation en pleine session. La cause tenait au role : il n'etait accorde
 * que sur {@code partner.approved}, un evenement emis UNE seule fois. S'il
 * echouait, rien ne le reparait, et chaque jeton renouvele revenait sans le
 * role.</p>
 *
 * <p>Ces tests couvrent la chaine entiere : l'ecriture du role, son retrait, le
 * rattrapage, et le contenu du jeton lui-meme.</p>
 */
class PartnerApprovedConsumerTests {

    private static final String SECRET = "une-cle-de-test-suffisamment-longue-pour-hmac-256-bits";

    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final AuthProcessedEventRepository processed = mock(AuthProcessedEventRepository.class);
    private final AuthEventOutbox outbox = mock(AuthEventOutbox.class);
    private final Role partnerRole = new Role(2L, Roles.PARTNER, LabelRole.PARTENAIRE);

    private PartnerApprovedConsumer consumer() {
        return new PartnerApprovedConsumer(new ObjectMapper(), users, roles, processed, outbox);
    }

    private User owner() {
        User user = new User();
        user.setId(42L);
        user.setRoles(new HashSet<>());
        user.setStatus(UserStatus.ACTIVE);
        when(processed.existsById(any())).thenReturn(false);
        when(users.findById(42L)).thenReturn(Optional.of(user));
        when(roles.findByCode(Roles.PARTNER)).thenReturn(Optional.of(partnerRole));
        return user;
    }

    /** Un evenement de la forme reelle, avec un identifiant neuf a chaque appel. */
    private static String event(String type, String status) {
        return event(type, status, false);
    }

    /** Le meme, marque comme rejeu de rattrapage. */
    private static String replayed(String type, String status) {
        return event(type, status, true);
    }

    private static String event(String type, String status, boolean replay) {
        StringBuilder payload = new StringBuilder("{\"ownerUserId\":\"42\"");
        if (status != null) payload.append(",\"status\":\"").append(status).append('"');
        if (replay) payload.append(",\"replay\":true");
        payload.append('}');
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"eventType\":\"" + type
                + "\",\"correlationId\":\"req-1\",\"payload\":" + payload + "}";
    }

    @Test
    @DisplayName("L'approbation ecrit le role, et une seule fois")
    void grantsPartnerRoleOnce() throws Exception {
        User user = owner();

        consumer().consume(event("partner.approved", null));

        assertTrue(user.getRoles().contains(partnerRole), "le role est ecrit");
        assertEquals(AccountType.PARTNER, user.getAccountType());
        verify(users).save(user);
        verify(outbox).roleAdded(user, "PARTNER", "req-1", false);
        verify(processed).save(any(AuthProcessedEvent.class));
    }

    @Test
    @DisplayName("Un role deja present n'emet rien de plus : l'ecriture est idempotente")
    void grantIsIdempotent() throws Exception {
        User user = owner();
        user.getRoles().add(partnerRole);

        consumer().consume(event("partner.approved", null));

        assertTrue(user.getRoles().contains(partnerRole));
        verify(outbox, never()).roleAdded(any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("Le rattrapage repare un role manquant, par partner.status_changed")
    void statusChangedRepairsAMissingRole() throws Exception {
        // C'est exactement le cas de Daryl : le dossier est APPROUVE, mais le role
        // manque parce que l'unique `partner.approved` n'avait pas abouti.
        User user = owner();

        consumer().consume(event("partner.status_changed", "APPROVED"));

        assertTrue(user.getRoles().contains(partnerRole), "le rattrapage ecrit le role");
        verify(outbox).roleAdded(user, "PARTNER", "req-1", false);
    }

    @Test
    @DisplayName("Un rejeu du rattrapage ne change plus rien")
    void statusChangedReplayIsIdempotent() throws Exception {
        User user = owner();
        PartnerApprovedConsumer consumer = consumer();

        consumer.consume(event("partner.status_changed", "APPROVED"));
        consumer.consume(event("partner.status_changed", "APPROVED"));
        consumer.consume(event("partner.status_changed", "APPROVED"));

        assertEquals(1, user.getRoles().size(), "un seul role, apres trois rejeux");
        verify(outbox).roleAdded(user, "PARTNER", "req-1", false);
    }

    @Test
    @DisplayName("Un rejet retire le role")
    void rejectionRevokesTheRole() throws Exception {
        User user = owner();
        user.getRoles().add(partnerRole);

        consumer().consume(event("partner.status_changed", "REJECTED"));

        assertFalse(user.getRoles().contains(partnerRole), "le role est retire");
        verify(outbox).roleRemoved(user, "PARTNER", "req-1", false);
    }

    @Test
    @DisplayName("Une suspension aussi, et le type de compte reste PARTNER")
    void suspensionRevokesTheRoleButKeepsTheAccountType() throws Exception {
        User user = owner();
        user.getRoles().add(partnerRole);
        user.setAccountType(AccountType.PARTNER);

        consumer().consume(event("partner.status_changed", "SUSPENDED"));

        assertFalse(user.getRoles().contains(partnerRole));
        // Le type de compte porte la protection de la suppression de compte : un
        // partenaire suspendu garde des engagements envers des tiers.
        assertEquals(AccountType.PARTNER, user.getAccountType());
    }

    @Test
    @DisplayName("Un retrait deja fait n'emet rien de plus")
    void revokeIsIdempotent() throws Exception {
        User user = owner();

        consumer().consume(event("partner.status_changed", "SUSPENDED"));

        assertFalse(user.getRoles().contains(partnerRole));
        verify(outbox, never()).roleRemoved(any(), any(), any(), anyBoolean());
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("Un dossier encore en relecture ne touche pas au role")
    void undecidedStatusesLeaveTheRoleAlone() throws Exception {
        for (String status : List.of("DRAFT", "SUBMITTED", "UNDER_REVIEW", "NEEDS_INFO", "REQUIRES_CHANGES")) {
            User user = owner();
            user.getRoles().add(partnerRole);

            consumer().consume(event("partner.status_changed", status));

            assertTrue(user.getRoles().contains(partnerRole), status + " ne retire pas le role");
        }
    }

    @Test
    @DisplayName("Un rejeu qui porte un proprietaire inconnu ne bloque pas les suivants")
    void anUnknownOwnerDoesNotPoisonTheReplay() throws Exception {
        when(processed.existsById(any())).thenReturn(false);
        when(users.findById(99L)).thenReturn(Optional.empty());
        String unknown = "{\"eventId\":\"" + UUID.randomUUID() + "\",\"eventType\":\"partner.status_changed\","
                + "\"correlationId\":\"req-1\",\"payload\":{\"ownerUserId\":\"99\",\"status\":\"APPROVED\"}}";

        consumer().consume(unknown);

        // Aucune exception : sinon la partition s'arreterait et le rattrapage
        // entier finirait en file morte, pour tous les partenaires suivants.
        verify(processed).save(any(AuthProcessedEvent.class));
    }

    @Test
    @DisplayName("CP 3 — un rejeu de rattrapage repare le role et n'envoie RIEN")
    void aReplayRepairsTheRoleWithoutNotifying() throws Exception {
        User user = owner();

        consumer().consume(replayed("partner.status_changed", "APPROVED"));

        // La projection se met a jour...
        assertTrue(user.getRoles().contains(partnerRole), "le role est bien repare");
        assertEquals(AccountType.PARTNER, user.getAccountType());
        verify(users).save(user);
        // ... et l'evenement emis porte le marqueur, que notification-service
        // regarde avant tout le reste. Sans lui, chaque partenaire repare
        // recevrait « votre role a ete ajoute » a chaque redeploiement.
        verify(outbox).roleAdded(user, "PARTNER", "req-1", true);
    }

    @Test
    @DisplayName("CP 3 — une decision NEUVE, elle, notifie normalement")
    void aRealDecisionStillNotifies() throws Exception {
        User user = owner();

        consumer().consume(event("partner.status_changed", "APPROVED"));

        verify(outbox).roleAdded(user, "PARTNER", "req-1", false);
    }

    @Test
    @DisplayName("CP 3 — un retrait par rejeu n'envoie rien non plus")
    void aReplayedRevocationIsSilent() throws Exception {
        User user = owner();
        user.getRoles().add(partnerRole);

        consumer().consume(replayed("partner.status_changed", "SUSPENDED"));

        assertFalse(user.getRoles().contains(partnerRole));
        verify(outbox).roleRemoved(user, "PARTNER", "req-1", true);
    }

    @Test
    @DisplayName("Le jeton renouvele porte le role que la base contient")
    void theRenewedTokenCarriesTheRole() {
        JwtService jwt = new JwtService(SECRET, "", 1_800_000L, "yeyamo", "yeyamo-mobile", "k1");
        User user = new User();
        user.setId(42L);
        user.setStatus(UserStatus.ACTIVE);
        user.setRoles(new HashSet<>(List.of(new Role(1L, Roles.USER, LabelRole.UTILISATEUR))));

        List<?> withoutPartner = rolesOf(jwt, jwt.generateAccessToken(user));
        assertFalse(withoutPartner.contains("PARTNER"), "sans le role en base, pas de role dans le jeton");

        // Le role est relu en base a CHAQUE emission : corriger la base suffit.
        user.getRoles().add(new Role(2L, Roles.PARTNER, LabelRole.PARTENAIRE));
        List<?> withPartner = rolesOf(jwt, jwt.generateAccessToken(user));
        assertTrue(withPartner.contains("PARTNER"), "le jeton suivant porte PARTNER");
        assertTrue(withPartner.contains("USER"), "et garde les roles existants");
    }

    @Test
    @DisplayName("Un explorateur ne recoit jamais PARTNER")
    void anExplorerNeverReceivesThePartnerRole() {
        JwtService jwt = new JwtService(SECRET, "", 1_800_000L, "yeyamo", "yeyamo-mobile", "k1");
        User explorer = new User();
        explorer.setId(7L);
        explorer.setStatus(UserStatus.ACTIVE);
        explorer.setRoles(new HashSet<>(List.of(new Role(1L, Roles.USER, LabelRole.UTILISATEUR))));

        assertFalse(rolesOf(jwt, jwt.generateAccessToken(explorer)).contains("PARTNER"));
    }

    /** Les roles portes par un jeton, lus comme le ferait un service protege. */
    private static List<?> rolesOf(JwtService jwt, String token) {
        var claims = Jwts.parser()
                .verifyWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return claims.get("roles", List.class);
    }
}
