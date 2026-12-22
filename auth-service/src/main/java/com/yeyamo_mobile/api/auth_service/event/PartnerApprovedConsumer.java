package com.yeyamo_mobile.api.auth_service.event;

import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * Le role {@code PARTNER}, aligne sur le statut du dossier partenaire (CP 3.0).
 *
 * <p>Ce composant est le seul endroit ou le role {@code PARTNER} est accorde ou
 * retire. Il consomme deux evenements de {@code partner-events}, sur un seul
 * groupe de consommation -- deux {@code @KafkaListener} sur le meme sujet avec le
 * meme groupe se partageraient les partitions, et chacun ne verrait qu'une part
 * des messages.</p>
 *
 * <ul>
 *   <li>{@code partner.approved} : la decision elle-meme. Conserve pour ne rien
 *       changer au chemin existant.</li>
 *   <li>{@code partner.status_changed} : emis par partner-service a CHAQUE
 *       transition, suspension et reintegration comprises, et rejoue par son
 *       rattrapage. C'est ce qui rend l'attribution reparable et reversible.</li>
 * </ul>
 *
 * <p><strong>Pourquoi les deux.</strong> {@code partner.approved} n'est emis
 * qu'une fois. S'il echoue -- le compte n'est pas encore replique ici, le role
 * n'est pas encore amorce --, le gestionnaire d'erreur finit par l'envoyer en
 * file morte et le role manque POUR TOUJOURS : rien ne le repare, et chaque
 * renouvellement de jeton rend alors un jeton sans le role. C'est ce qui faisait
 * perdre son espace de creation a un partenaire pourtant approuve.</p>
 *
 * <p>Le role n'est jamais lu depuis un jeton : il est relu en base a chaque
 * emission de jeton ({@code JwtService.generateAccessToken}), connexion comme
 * renouvellement. Corriger la base suffit donc a corriger le prochain jeton.</p>
 */
@Component
public class PartnerApprovedConsumer {
    /** Les statuts qui donnent droit au role. */
    private static final Set<String> GRANTS = Set.of("APPROVED");

    /**
     * Les statuts qui le retirent.
     *
     * <p>Decision de Daryl (CP 3.0) : un dossier refuse ou suspendu perd le role.
     * Elle remplace la note de partner-service, qui laissait le role en place et
     * s'appuyait sur le seul statut.</p>
     */
    private static final Set<String> REVOKES = Set.of("REJECTED", "SUSPENDED", "DELETED");

    private static final Logger log = LoggerFactory.getLogger(PartnerApprovedConsumer.class);

    private final ObjectMapper mapper;
    private final UserRepository users;
    private final RoleRepository roles;
    private final AuthProcessedEventRepository processed;
    private final AuthEventOutbox outbox;

    public PartnerApprovedConsumer(ObjectMapper mapper, UserRepository users, RoleRepository roles,
            AuthProcessedEventRepository processed, AuthEventOutbox outbox) {
        this.mapper = mapper;
        this.users = users;
        this.roles = roles;
        this.processed = processed;
        this.outbox = outbox;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.partner-events:partner-events}",
            groupId = "${spring.kafka.consumer.group-id:auth-service}")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String type = text(event, "eventType");
        boolean approval = "partner.approved".equals(type);
        boolean statusChange = "partner.status_changed".equals(type);
        if (!approval && !statusChange) return;
        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (processed.existsById(eventId)) return;
        JsonNode payload = event.path("payload");
        String correlation = text(event, "correlationId");

        /*
         * Un rejeu de rattrapage porte TOUS les partenaires, y compris ceux dont
         * le compte n'existe pas ici -- un dossier abandonne, un compte supprime.
         * Une exception sur l'un d'eux arreterait la partition et finirait en file
         * morte : le rejeu entier serait perdu pour les suivants. La decision
         * elle-meme, elle, garde son comportement d'origine et leve.
         */
        Long userId = ownerUserId(payload);
        User user = userId == null ? null : users.findById(userId).orElse(null);
        if (user == null) {
            if (approval) {
                throw new IllegalStateException("Partner owner does not exist in auth-service");
            }
            log.warn("event=PARTNER_ROLE_OWNER_UNKNOWN eventType={}", type);
            processed.save(new AuthProcessedEvent(eventId, type));
            return;
        }

        /*
         * CP 3. Un rejeu de rattrapage repare le role, mais ne notifie personne :
         * le marqueur voyage jusqu'a l'evenement `user.role_added` emis plus bas,
         * et notification-service l'ignore. Une decision neuve, elle, notifie
         * normalement.
         */
        boolean replay = payload.path("replay").asBoolean(false);
        String status = approval ? "APPROVED" : text(payload, "status");
        if (status != null && GRANTS.contains(status)) {
            grant(user, correlation, replay);
        } else if (status != null && REVOKES.contains(status)) {
            revoke(user, correlation, replay);
        }
        // Tout autre statut -- DRAFT, SUBMITTED, UNDER_REVIEW, NEEDS_INFO,
        // REQUIRES_CHANGES -- ne touche pas au role : le dossier n'a pas encore
        // ete tranche, et un dossier en relecture ne doit pas perdre son acces.
        processed.save(new AuthProcessedEvent(eventId, type));
    }

    /** Accorde le role. Idempotent : un role deja present n'emet aucun evenement. */
    private void grant(User user, String correlation, boolean replay) {
        Role role = roles.findByCode(Roles.PARTNER)
                .orElseThrow(() -> new IllegalStateException("PARTNER role is not seeded"));
        user.setAccountType(AccountType.PARTNER);
        boolean roleAdded = user.getRoles().add(role);
        users.save(user);
        if (roleAdded) outbox.roleAdded(user, Roles.PARTNER.name(), correlation, replay);
        log.info("event=PARTNER_ROLE_GRANTED added={} replay={}", roleAdded, replay);
    }

    /**
     * Retire le role. Idempotent lui aussi.
     *
     * <p>{@code accountType} reste {@code PARTNER} : c'est ce qui garde la
     * protection de la suppression de compte, qui refuse un compte rattache a un
     * espace partenaire. Le role dit ce qu'on a le droit de faire, le type de
     * compte dit ce qu'on est.</p>
     */
    private void revoke(User user, String correlation, boolean replay) {
        boolean roleRemoved = user.getRoles().removeIf(role -> role.getCode() == Roles.PARTNER);
        if (roleRemoved) {
            users.save(user);
            outbox.roleRemoved(user, Roles.PARTNER.name(), correlation, replay);
        }
        log.info("event=PARTNER_ROLE_REVOKED removed={} replay={}", roleRemoved, replay);
    }

    /** L'identifiant du proprietaire, ou null s'il est absent ou illisible. */
    private Long ownerUserId(JsonNode payload) {
        String value = text(payload, "ownerUserId");
        if (value == null || value.isBlank()) return null;
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
