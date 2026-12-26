package com.yeyamo_mobile.api.auth_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.auth_service.dto.OtpVerificationRequest;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.event.AuthOutboxEvent;
import com.yeyamo_mobile.api.auth_service.event.AuthOutboxRepository;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;
import com.yeyamo_mobile.api.auth_service.security.JwtService;

/**
 * H2 1.4 - La preuve de l'adresse sort d'auth-service, et on peut la lire.
 *
 * <p><strong>Le defaut.</strong> Sur le chemin adresse + mot de passe,
 * {@code user.created} part a l'inscription ({@code AuthService:204}), AVANT
 * l'envoi du code de verification ({@code :205}) : le compte est
 * {@code PENDING}, l'adresse n'est prouvee par personne. Sur le chemin OAuth il
 * part APRES ({@code AuthService:497-504}), le fournisseur ayant deja prouve
 * l'adresse. Les deux evenements etaient pourtant IDENTIQUES -- aucun champ ne
 * les distinguait -- et la verification, quand elle finissait par arriver,
 * n'emettait rien du tout.</p>
 *
 * <p><strong>Ce que cela cassait.</strong> Un consommateur qui accorde un droit
 * sur la foi d'une adresse -- l'invitation d'equipe de T2-D 5.1 -- ne pouvait
 * que l'accorder trop tot. Voir
 * {@code InvitationNotConsumedBeforeEmailVerificationTest} cote ticket-service :
 * ces deux classes forment une seule preuve, de part et d'autre de Kafka.</p>
 */
class EmailProofIsPublishedTest {

    private UserRepository users;
    private OtpService otpService;
    private RecordingOutbox rows;
    private AuthService service;
    private AuthEventOutbox outbox;

    // `findAndRegisterModules` : la charge utile porte des `Instant`
    // (`occurredAt`), que Jackson ne sait serialiser qu'avec JSR-310 -- le vrai
    // bean du service l'a, un `new ObjectMapper()` nu ne l'a pas.
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        otpService = mock(OtpService.class);
        rows = new RecordingOutbox();
        outbox = new AuthEventOutbox(rows, JSON);
        JwtService jwt = mock(JwtService.class);
        when(jwt.accessTokenExpirationMs()).thenReturn(1_800_000L);
        service = new AuthService(users, mock(OAuthAccountRepository.class), mock(RoleRepository.class),
                mock(PasswordEncoder.class), mock(AuthenticationManager.class), jwt,
                mock(RefreshTokenService.class), mock(OAuthTokenVerifier.class), otpService,
                mock(EmailService.class), mock(LoginAttemptService.class), outbox,
                mock(AntiBotVerifier.class));
    }

    // ---- le champ ajoute a `user.created` --------------------------------

    /**
     * Le champ qui manquait : sans lui, les deux chemins d'inscription sont
     * indiscernables pour tout consommateur.
     */
    @Test
    @DisplayName("Un compte cree par adresse + mot de passe annonce emailVerified = false")
    void anAccountCreatedByPasswordAnnouncesAnUnprovenAddress() {
        outbox.userCreated(unverified(), "Scanneur", null);

        JsonNode payload = onlyPayload("user.created");
        assertTrue(payload.has("emailVerified"),
                "sans ce champ, un consommateur ne peut pas savoir si l'adresse est prouvee");
        assertFalse(payload.get("emailVerified").asBoolean(),
                "a l'inscription le code n'est meme pas encore parti (AuthService:204 precede :205)");
    }

    @Test
    @DisplayName("Un compte cree par OAuth annonce emailVerified = true")
    void anAccountCreatedByOauthAnnouncesAProvenAddress() {
        User user = unverified();
        user.setEmailVerifiedAt(Instant.parse("2026-12-26T10:00:00Z"));
        user.setStatus(UserStatus.ACTIVE);

        outbox.userCreated(user, "Scanneur", null);

        assertTrue(onlyPayload("user.created").get("emailVerified").asBoolean(),
                "le fournisseur a deja prouve l'adresse (AuthService:497-504)");
    }

    /**
     * Un compte sans adresse -- inscription par telephone -- vaut faux, pas nul.
     *
     * <p>Un nul serait lu comme « inconnu » par un consommateur prudent et comme
     * faux par un autre ; il n'y a rien a prouver, donc c'est faux.</p>
     */
    @Test
    @DisplayName("Un compte sans adresse annonce emailVerified = false")
    void anAccountWithoutAnAddressAnnouncesFalse() {
        User user = unverified();
        user.setEmail(null);
        user.setPhone("+237600000000");

        outbox.userCreated(user, "Scanneur", null);

        JsonNode payload = onlyPayload("user.created");
        assertFalse(payload.get("emailVerified").isNull(), "jamais nul");
        assertFalse(payload.get("emailVerified").asBoolean());
    }

    // ---- l'evenement qui n'existait pas ----------------------------------

    @Test
    @DisplayName("La verification du code emet user.email_verified")
    void confirmingTheCodePublishesTheProof() {
        User user = unverified();
        when(users.findByEmail("scanneur@exemple.test")).thenReturn(Optional.of(user));

        service.confirmEmailVerification(new OtpVerificationRequest("scanneur@exemple.test", "123456"));

        JsonNode payload = onlyPayload("user.email_verified");
        assertEquals("42", payload.get("userId").asText());
        assertEquals("scanneur@exemple.test", payload.get("email").asText(),
                "c'est l'adresse, et elle seule, qui permet d'apparier une invitation");
        assertTrue(payload.get("emailVerified").asBoolean());
        assertEquals("ACTIVE", payload.get("status").asText());
    }

    /**
     * Une adresse DEJA prouvee ne reemet rien.
     *
     * <p>Sans cette garde, redemander un code sur un compte actif rejouerait la
     * consommation d'invitations -- or une invitation consommee ne peut plus
     * etre honoree pour personne d'autre.</p>
     */
    @Test
    @DisplayName("Une adresse deja prouvee ne reemet pas la preuve")
    void anAlreadyProvenAddressDoesNotRepublishTheProof() {
        User user = unverified();
        user.setStatus(UserStatus.ACTIVE);
        user.setEmailVerifiedAt(Instant.parse("2026-12-20T08:00:00Z"));
        when(users.findByEmail("scanneur@exemple.test")).thenReturn(Optional.of(user));

        service.confirmEmailVerification(new OtpVerificationRequest("scanneur@exemple.test", "123456"));

        assertTrue(rows.types("user.email_verified").isEmpty(),
                "une preuve deja acquise n'est pas une nouvelle preuve");
    }

    /** Aucune donnee personnelle de trop dans la charge utile. */
    @Test
    @DisplayName("La preuve ne transporte ni telephone, ni ville, ni position")
    void theProofCarriesNoExtraPersonalData() {
        User user = unverified();
        user.setPhone("+237600000000");
        when(users.findByEmail("scanneur@exemple.test")).thenReturn(Optional.of(user));

        service.confirmEmailVerification(new OtpVerificationRequest("scanneur@exemple.test", "123456"));

        JsonNode payload = onlyPayload("user.email_verified");
        List<String> fields = new ArrayList<>();
        payload.fieldNames().forEachRemaining(fields::add);
        assertEquals(List.of("userId", "email", "emailVerified", "status"), fields,
                "la charge utile se limite a ce qui sert a apparier une invitation");
    }

    // ---- doublures -------------------------------------------------------

    private static User unverified() {
        User user = new User();
        user.setId(42L);
        user.setEmail("scanneur@exemple.test");
        user.setStatus(UserStatus.PENDING);
        return user;
    }

    private JsonNode onlyPayload(String eventType) {
        List<JsonNode> matching = rows.types(eventType);
        assertEquals(1, matching.size(), "un seul evenement " + eventType + " attendu");
        return matching.get(0).path("payload");
    }

    /** Un depot qui garde les lignes ecrites, pour relire leur charge utile. */
    private static class RecordingOutbox implements AuthOutboxRepository {
        final List<AuthOutboxEvent> saved = new ArrayList<>();

        List<JsonNode> types(String eventType) {
            List<JsonNode> out = new ArrayList<>();
            for (AuthOutboxEvent row : saved) {
                if (!eventType.equals(row.getEventType())) {
                    continue;
                }
                try {
                    out.add(JSON.readTree(row.getPayload()));
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            }
            return out;
        }

        @Override
        public <S extends AuthOutboxEvent> S save(S entity) {
            saved.add(entity);
            return entity;
        }

        @Override public List<AuthOutboxEvent> findTop100ByPublishedAtIsNullOrderByOccurredAtAsc() { return List.of(); }
        @Override public List<AuthOutboxEvent> findAll() { return List.copyOf(saved); }
        @Override public List<AuthOutboxEvent> findAll(org.springframework.data.domain.Sort sort) { return findAll(); }
        @Override public org.springframework.data.domain.Page<AuthOutboxEvent> findAll(org.springframework.data.domain.Pageable pageable) { throw new UnsupportedOperationException(); }
        @Override public List<AuthOutboxEvent> findAllById(Iterable<java.util.UUID> ids) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> List<S> saveAll(Iterable<S> entities) { entities.forEach(this::save); return List.of(); }
        @Override public Optional<AuthOutboxEvent> findById(java.util.UUID id) { return Optional.empty(); }
        @Override public boolean existsById(java.util.UUID id) { return false; }
        @Override public long count() { return saved.size(); }
        @Override public void deleteById(java.util.UUID id) { }
        @Override public void delete(AuthOutboxEvent entity) { saved.remove(entity); }
        @Override public void deleteAllById(Iterable<? extends java.util.UUID> ids) { }
        @Override public void deleteAll(Iterable<? extends AuthOutboxEvent> entities) { }
        @Override public void deleteAll() { saved.clear(); }
        @Override public void flush() { }
        @Override public <S extends AuthOutboxEvent> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends AuthOutboxEvent> List<S> saveAllAndFlush(Iterable<S> entities) { return saveAll(entities); }
        @Override public void deleteAllInBatch(Iterable<AuthOutboxEvent> entities) { }
        @Override public void deleteAllByIdInBatch(Iterable<java.util.UUID> ids) { }
        @Override public void deleteAllInBatch() { saved.clear(); }
        @Override public AuthOutboxEvent getOne(java.util.UUID id) { throw new UnsupportedOperationException(); }
        @Override public AuthOutboxEvent getById(java.util.UUID id) { throw new UnsupportedOperationException(); }
        @Override public AuthOutboxEvent getReferenceById(java.util.UUID id) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> Optional<S> findOne(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> List<S> findAll(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> List<S> findAll(org.springframework.data.domain.Example<S> example, org.springframework.data.domain.Sort sort) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> org.springframework.data.domain.Page<S> findAll(org.springframework.data.domain.Example<S> example, org.springframework.data.domain.Pageable pageable) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> long count(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent> boolean exists(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends AuthOutboxEvent, R> R findBy(org.springframework.data.domain.Example<S> example, java.util.function.Function<org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { throw new UnsupportedOperationException(); }
    }
}
