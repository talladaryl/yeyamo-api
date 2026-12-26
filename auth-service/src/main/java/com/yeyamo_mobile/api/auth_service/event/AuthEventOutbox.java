package com.yeyamo_mobile.api.auth_service.event;

import java.time.Instant;
import java.util.*;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.auth_service.models.User;

@Component
public class AuthEventOutbox {
    private final AuthOutboxRepository repo;
    private final ObjectMapper mapper;
    private final ProfileIdLookup profileIds;

    // Deux constructeurs : Spring doit savoir lequel prendre.
    @org.springframework.beans.factory.annotation.Autowired
    public AuthEventOutbox(AuthOutboxRepository r, ObjectMapper m, ProfileIdLookup profileIds) {
        repo = r;
        mapper = m;
        this.profileIds = profileIds;
    }

    /** Conserve pour les tests qui n'ont pas besoin du profil social. */
    public AuthEventOutbox(AuthOutboxRepository r, ObjectMapper m) {
        this(r, m, authUserId -> null);
    }

    /** Le profil social d'un compte, quand auth-service le connait. */
    public interface ProfileIdLookup {
        UUID profileIdOf(String authUserId);
    }

    /** Conservee pour les appelants qui n'ont aucun nom a transmettre. */
    public void userCreated(User user, String correlationId) {
        userCreated(user, null, correlationId);
    }

    /**
     * {@code user.created}, avec le nom affiche choisi a l'inscription.
     *
     * <p>Le champ {@code displayName} est ajoute ; aucun champ existant n'est
     * renomme ni retire, les consommateurs deja en place restent valides.</p>
     */
    public void userCreated(User user, String displayName, String correlationId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("userId", String.valueOf(user.getId()));
        p.put("displayName", displayName);
        p.put("email", user.getEmail());
        p.put("phone", user.getPhone());
        p.put("status", user.getStatus().name());
        /*
         * H2 1.4. Si l'adresse est VERIFIEE a cet instant.
         *
         * Champ AJOUTE : aucun consommateur existant ne change. Il existe parce
         * que `user.created` part AVANT la verification sur le chemin adresse +
         * mot de passe (`AuthService:204` precede `sendEmailVerificationOtp` en
         * `:205`), et APRES elle sur le chemin OAuth (`AuthService:497-504`, le
         * fournisseur l'a deja verifiee). Un consommateur qui accorde un droit
         * sur la foi d'une adresse -- l'invitation d'equipe de T2-D 5.1 -- ne
         * peut pas distinguer les deux sans cette information, et accorderait
         * donc ce droit a qui s'inscrit avec l'adresse d'un autre.
         *
         * Un compte sans adresse vaut `false` : il n'y a rien a verifier, et
         * aucune invitation par adresse ne peut le concerner.
         */
        p.put("emailVerified", user.getEmail() != null && user.getEmailVerifiedAt() != null);
        // Add geographic fields
        p.put("countryCode", user.getCountryCode());
        p.put("cityId", user.getCityId() != null ? user.getCityId().toString() : null);
        p.put("preferredLanguageCode", user.getPreferredLanguageCode());
        p.put("timezone", user.getTimezone());
        append("user.created", String.valueOf(user.getId()), String.valueOf(user.getId()), correlationId, p);
    }

    /**
     * {@code user.email_verified} : l'adresse de ce compte vient d'etre prouvee
     * (H2 1.4).
     *
     * <p>Il n'existait aucun evenement de verification : un service qui attend
     * une adresse prouvee -- l'invitation d'equipe de T2-D 5.1 -- n'avait aucun
     * moyen d'apprendre qu'elle l'etait devenue. Il devait donc, soit accorder
     * le droit trop tot sur la foi de {@code user.created}, soit ne l'accorder
     * jamais.</p>
     *
     * <p>La charge utile porte l'adresse : c'est elle, et elle seule, qui permet
     * d'apparier une invitation en attente. Elle ne figure dans aucun journal --
     * ni ici, ni chez le consommateur.</p>
     */
    public void emailVerified(User user, String correlationId) {
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            return;
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("userId", String.valueOf(user.getId()));
        p.put("email", user.getEmail());
        p.put("emailVerified", true);
        p.put("status", user.getStatus() == null ? null : user.getStatus().name());
        append("user.email_verified", String.valueOf(user.getId()), String.valueOf(user.getId()), correlationId, p);
    }

    /**
     * {@code user.identity_backfill} : la meme identite, rejouee (T2-A 1.4).
     *
     * <p>Meme forme de charge utile que {@code user.created}, <strong>moins
     * l'e-mail et le telephone</strong> : user-service n'en a pas besoin pour
     * creer un profil, et les omettre garde referral-service inerte, qui n'agit
     * que sur un e-mail present.</p>
     *
     * <p>Un type a part, et non un second {@code user.created} : ce dernier
     * declenche le message de bienvenue de notification-service. Le marqueur
     * {@code replay} est pose en plus, pour que meme un consommateur qui
     * traiterait ce type a l'avenir n'envoie rien.</p>
     */
    public void identityBackfilled(User user, String displayName, String correlationId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("userId", String.valueOf(user.getId()));
        p.put("displayName", displayName);
        p.put("status", user.getStatus().name());
        p.put("countryCode", user.getCountryCode());
        p.put("cityId", user.getCityId() != null ? user.getCityId().toString() : null);
        p.put("preferredLanguageCode", user.getPreferredLanguageCode());
        p.put("timezone", user.getTimezone());
        p.put("replay", true);
        append("user.identity_backfill", String.valueOf(user.getId()), "auth-service-backfill", correlationId, p);
    }

    /**
     * {@code user.deletion_requested} : le compte est desactive, rien n'est
     * detruit. Les consommateurs masquent ; l'echeance leur dit jusqu'a quand.
     */
    public void accountDeletionRequested(User user, Instant scheduledDeletionAt, String correlationId) {
        Map<String, Object> p = deletionPayload(user);
        p.put("scheduledDeletionAt", scheduledDeletionAt);
        append("user.deletion_requested", String.valueOf(user.getId()), String.valueOf(user.getId()), correlationId, p);
    }

    /** {@code user.deletion_cancelled} : retour exact a l'etat precedent. */
    public void accountDeletionCancelled(User user, String correlationId) {
        append("user.deletion_cancelled", String.valueOf(user.getId()), String.valueOf(user.getId()),
                correlationId, deletionPayload(user));
    }

    /** {@code user.deleted} : effacement et anonymisation, a l'echeance. */
    public void accountDeleted(User user, String correlationId) {
        append("user.deleted", String.valueOf(user.getId()), String.valueOf(user.getId()),
                correlationId, deletionPayload(user));
    }

    /**
     * Charge utile commune aux trois evenements.
     *
     * <p>{@code profileId} n'est present que si auth-service le connait : il
     * arrive par la projection du profil social et peut manquer si celui-ci n'a
     * pas encore ete projete. Les consommateurs travaillent de toute facon sur
     * {@code authUserId}, qui est la cle des contenus.</p>
     */
    private Map<String, Object> deletionPayload(User user) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("authUserId", String.valueOf(user.getId()));
        UUID profileId = profileIds.profileIdOf(String.valueOf(user.getId()));
        if (profileId != null) p.put("profileId", profileId.toString());
        p.put("occurredAt", Instant.now());
        return p;
    }

    public void roleAdded(User user, String role, String correlationId) {
        roleAdded(user, role, correlationId, false);
    }

    /**
     * @param replay vrai quand le role est repare par un rattrapage, et non
     *   accorde par une decision neuve. Le marqueur voyage jusqu'a
     *   notification-service, qui n'envoie alors rien : sans lui, un rattrapage
     *   ferait partir « votre role a ete ajoute » a chaque partenaire repare, a
     *   chaque redeploiement. Les projections, elles, ne le regardent pas.
     */
    public void roleAdded(User user, String role, String correlationId, boolean replay) {
        append("user.role_added", String.valueOf(user.getId()), "partner-service", correlationId,
                rolePayload(user, role, replay));
    }

    /**
     * Le pendant de {@link #roleAdded} (CP 3.0).
     *
     * <p>Un dossier refuse, suspendu ou supprime retire le role. Sans cet
     * evenement, les projections qui suivent {@code user.role_added} ne
     * verraient jamais le retrait.</p>
     */
    public void roleRemoved(User user, String role, String correlationId) {
        roleRemoved(user, role, correlationId, false);
    }

    /** @param replay voir {@link #roleAdded(User, String, String, boolean)}. */
    public void roleRemoved(User user, String role, String correlationId, boolean replay) {
        append("user.role_removed", String.valueOf(user.getId()), "partner-service", correlationId,
                rolePayload(user, role, replay));
    }

    /** La charge utile d'un changement de role, marqueur de rejeu compris. */
    private static Map<String, Object> rolePayload(User user, String role, boolean replay) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", String.valueOf(user.getId()));
        payload.put("role", role);
        if (replay) payload.put("replay", true);
        return payload;
    }

    public void adminChanged(User user, String eventType, String actor, String reason, String correlationId,
            Map<String, Object> changes) {
        Map<String, Object> p = new LinkedHashMap<>(changes);
        p.put("userId", String.valueOf(user.getId()));
        p.put("reason", reason);
        append(eventType, String.valueOf(user.getId()), actor, correlationId, p);
    }

    public void adminExport(String actor, String correlationId, Map<String, Object> filters) {
        append("admin.platform_users_exported", "platform-users", actor, correlationId, filters);
    }

    public void passwordChanged(User user, String correlationId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("userId", String.valueOf(user.getId()));
        p.put("email", user.getEmail());
        p.put("changedAt", Instant.now());
        append("user.password_changed", String.valueOf(user.getId()), String.valueOf(user.getId()), correlationId, p);
    }

    private void append(String type, String aggregate, String actor, String correlation, Map<String, Object> payload) {
        try {
            UUID id = UUID.randomUUID();
            Instant now = Instant.now();
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("eventId", id);
            e.put("eventType", type);
            e.put("eventVersion", 1);
            e.put("occurredAt", now);
            e.put("producer", "auth-service");
            e.put("correlationId", correlation);
            e.put("actorId", actor);
            e.put("payload", payload);
            AuthOutboxEvent row = new AuthOutboxEvent();
            row.setId(id);
            row.setAggregateId(aggregate);
            row.setEventType(type);
            row.setPayload(mapper.writeValueAsString(e));
            row.setOccurredAt(now);
            repo.save(row);
        } catch (Exception x) {
            throw new IllegalStateException("Unable to create auth event", x);
        }
    }
}
