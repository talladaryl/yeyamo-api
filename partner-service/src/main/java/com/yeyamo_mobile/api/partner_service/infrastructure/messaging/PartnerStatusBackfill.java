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
    /** Change d'identifiant si un nouveau rattrapage complet devient necessaire. */
    static final String RUN_ID = "partner.status_changed.v1";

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
            Instant occurredAt = partner.getStatusChangedAt() == null ? partner.getUpdatedAt() : partner.getStatusChangedAt();
            payload.put("occurredAt", (occurredAt == null ? Instant.now() : occurredAt).toString());
            outbox.append("partner.status_changed", partner.getId(), "partner-service-backfill", RUN_ID, payload);
            published++;
        }
        marks.save(new PartnerStatusBackfillEntity(RUN_ID, published, Instant.now()));
        log.info("event=PARTNER_STATUS_BACKFILL_DONE runId={} partners={}", RUN_ID, published);
        return published;
    }
}
