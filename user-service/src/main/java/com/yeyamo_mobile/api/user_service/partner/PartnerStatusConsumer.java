package com.yeyamo_mobile.api.user_service.partner;

import java.time.Instant;
import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tient a jour la projection locale depuis {@code partner.status_changed}.
 *
 * <p>Groupe de consommateurs dedie : la projection ne doit pas partager son curseur
 * avec les autres consommateurs du service.</p>
 */
@Component
public class PartnerStatusConsumer {
    private final ObjectMapper mapper;
    private final PartnerStatusProjectionRepository partners;

    public PartnerStatusConsumer(ObjectMapper mapper, PartnerStatusProjectionRepository partners) {
        this.mapper = mapper;
        this.partners = partners;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.partner-events:partner-events}",
            groupId = "${spring.kafka.consumer.group-id:user-service}-partner-status")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        if (!"partner.status_changed".equals(text(event, "eventType"))) {
            return;
        }
        JsonNode payload = event.path("payload");
        String rawPartnerId = text(payload, "partnerId");
        String owner = text(payload, "ownerUserId");
        String status = text(payload, "status");
        if (rawPartnerId == null || owner == null || status == null) {
            return;
        }
        Instant occurredAt = instant(text(payload, "occurredAt"), text(event, "occurredAt"));
        if (occurredAt == null) {
            return;
        }
        UUID partnerId = UUID.fromString(rawPartnerId);
        PartnerStatusProjection projection = partners.findById(partnerId).orElse(null);
        if (projection == null) {
            partners.save(new PartnerStatusProjection(partnerId, owner, status, occurredAt));
            renameHandleOnApproval(owner, status, payload);
            return;
        }
        // Un evenement plus ancien, ou rejoue, ne doit pas revenir en arriere.
        if (!projection.accepts(occurredAt)) {
            return;
        }
        projection.apply(owner, status, occurredAt);
        partners.save(projection);
        renameHandleOnApproval(owner, status, payload);
    }

    /**
     * A l'approbation, l'identifiant public devient celui du nom commercial (T2-D 1.2).
     *
     * <p>C'est LE SERVEUR qui le fait, a la reception de l'evenement d'approbation
     * que ce consommateur traite deja -- jamais le mobile. Le nom commercial vient
     * du meme message : {@code tradeName} si le partenaire en a un, sinon
     * {@code legalName}, que la charge utile portait deja.</p>
     *
     * <p>{@code renameGenerated} refuse de lui-meme un identifiant CHOISI
     * explicitement : seul un « @explorateur… » genere cede la place. Et il
     * conserve l'ancien identifiant en alias, donc les liens deja partages
     * continuent d'aboutir.</p>
     *
     * <p>Un echec ici ne doit pas faire echouer la projection de statut, qui est
     * la raison d'etre de ce consommateur : le role PARTNER et la certification
     * priment sur un identifiant plus joli.</p>
     */
    private void renameHandleOnApproval(String owner, String status, JsonNode payload) {
        if (handles == null || !"APPROVED".equals(status)) {
            return;
        }
        String tradeName = text(payload, "tradeName");
        String legalName = text(payload, "legalName");
        String preferred = tradeName != null && !tradeName.isBlank() ? tradeName : legalName;
        if (preferred == null || preferred.isBlank()) {
            return;
        }
        try {
            profiles.findByAuthUserId(owner)
                    .ifPresent(profile -> handles.renameGenerated(profile, preferred));
        } catch (RuntimeException failure) {
            log.warn("event=PUBLIC_HANDLE_RENAME_FAILED reason={}", failure.getClass().getSimpleName());
        }
    }

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(PartnerStatusConsumer.class);

    /**
     * Injectes par mutateur et {@code required = false} : absents, le statut
     * continue d'etre projete exactement comme avant, et seul le renommage de
     * l'identifiant est inactif.
     */
    private com.yeyamo_mobile.api.user_service.handle.PublicHandleService handles;
    private com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataUserProfileRepository profiles;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHandles(com.yeyamo_mobile.api.user_service.handle.PublicHandleService value) { this.handles = value; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setProfiles(
            com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataUserProfileRepository value) {
        this.profiles = value;
    }

    private Instant instant(String first, String fallback) {
        for (String value : new String[] { first, fallback }) {
            if (value == null) continue;
            try {
                return Instant.parse(value);
            } catch (RuntimeException ignored) {
                // Valeur illisible : on essaie la suivante.
            }
        }
        return null;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
