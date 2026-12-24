package com.yeyamo_mobile.api.partner_service.infrastructure.messaging;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.partner_service.application.port.PartnerOutboxPort;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.PartnerEntity;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.SpringPartnerRepository;

/**
 * Publie une fois l'etat de statut de chaque partenaire deja existant, pour que les
 * projections des autres services partent d'un etat complet plutot que de n'apprendre
 * un partenaire qu'a sa prochaine decision.
 *
 * <p>Idempotent : la ligne de marquage est ecrite dans la meme transaction que les
 * evenements, donc un redemarrage ne republie rien.</p>
 */
@Component
public class PartnerStatusBackfill implements ApplicationRunner {
    /**
     * Change d'identifiant si un nouveau rattrapage complet devient necessaire.
     *
     * <p>CP 3.0 : passe a {@code v2}. Le premier rejeu n'avait servi qu'aux
     * projections de statut ; auth-service, lui, ignorait
     * {@code partner.status_changed} et n'accordait le role {@code PARTNER} que
     * sur {@code partner.approved}, emis une seule fois. Un partenaire approuve
     * dont cet unique evenement avait echoue n'avait donc PLUS AUCUN moyen de
     * recevoir son role. Ce second rejeu republie l'etat de chaque dossier et
     * repare le role de tous ceux-la, en une fois.</p>
     */
    /**
     * {@code v3} : T2-D 1.2 ajoute {@code legalName} et {@code tradeName} a la
     * charge utile, dont user-service derive l'identifiant public d'un
     * partenaire approuve. Les partenaires deja approuves n'ont jamais recu
     * d'evenement portant leur nom commercial -- le rejeu le leur apporte, une
     * seule fois.
     */
    static final String RUN_ID = "partner.status_changed.v3";

    private static final Logger log = LoggerFactory.getLogger(PartnerStatusBackfill.class);

    private final SpringPartnerRepository partners;
    private final PartnerStatusBackfillRepository marks;
    private final PartnerOutboxPort outbox;

    public PartnerStatusBackfill(SpringPartnerRepository partners, PartnerStatusBackfillRepository marks,
            PartnerOutboxPort outbox) {
        this.partners = partners;
        this.marks = marks;
        this.outbox = outbox;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        publishOnce();
    }

    @Transactional
    public int publishOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        int published = 0;
        for (PartnerEntity partner : partners.findAll()) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("partnerId", partner.getId());
            payload.put("ownerUserId", partner.getOwnerUserId());
            payload.put("status", partner.getStatus().name());
            payload.put("previousStatus", null);
            payload.put("reason", partner.getStatusReason());
            // T2-D 1.2 : les deux noms, pour que user-service puisse deriver
            // l'identifiant public. `tradeName` d'abord, `legalName` en repli --
            // c'est la regle ecrite dans `PartnerStatusConsumer`.
            payload.put("legalName", partner.getLegalName());
            payload.put("tradeName", partner.getTradeName());
            Instant occurredAt = partner.getStatusChangedAt() == null ? partner.getUpdatedAt() : partner.getStatusChangedAt();
            payload.put("occurredAt", (occurredAt == null ? Instant.now() : occurredAt).toString());
            /*
             * CP 3. Le marqueur de rejeu. Les projections l'ignorent et
             * s'appliquent normalement ; notification-service, lui, n'envoie
             * rien. Sans lui, un rattrapage qui repare un role ferait partir une
             * notification « votre role a ete ajoute » a chaque partenaire
             * concerne, a chaque redeploiement.
             */
            payload.put("replay", true);
            outbox.append("partner.status_changed", partner.getId(), "partner-service-backfill", RUN_ID, payload);
            published++;
        }
        marks.save(new PartnerStatusBackfillEntity(RUN_ID, published, Instant.now()));
        log.info("event=PARTNER_STATUS_BACKFILL_DONE runId={} partners={}", RUN_ID, published);
        return published;
    }
}
