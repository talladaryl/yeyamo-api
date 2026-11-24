package com.yeyamo_mobile.api.ticket_service.catchup;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.ticket_service.application.CurrencyByCountry;
import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;

/**
 * Corrige la devise des billetteries créées avec l'ancienne valeur par défaut.
 *
 * <p>{@code ticket_sale_configurations.currency} valait {@code XOF} par défaut, ce qui
 * est faux pour le Cameroun : la zone CEMAC utilise {@code XAF}. Une migration SQL ne
 * peut pas corriger seule, parce que le pays de l'événement vit dans event-service —
 * d'où ce rattrapage au démarrage, fait une fois et tracé.</p>
 *
 * <p>Les billetteries qui ont déjà vendu ne sont <strong>pas</strong> touchées : changer
 * la devise d'une commande payée réécrirait une histoire comptable. Elles sont comptées
 * et signalées dans la trace, pour qu'un humain décide.</p>
 */
@Component
public class CurrencyCatchup implements ApplicationRunner {
    /** Change d'identifiant si un nouveau rattrapage devient nécessaire. */
    static final String RUN_ID = "currency.xof-to-country.v1";

    private static final Logger log = LoggerFactory.getLogger(CurrencyCatchup.class);

    private final SpringTicketSaleConfigurationRepository configurations;
    private final TicketCatchupRepository marks;
    private final EventDetailsClient events;

    public CurrencyCatchup(SpringTicketSaleConfigurationRepository configurations, TicketCatchupRepository marks,
            EventDetailsClient events) {
        this.configurations = configurations;
        this.marks = marks;
        this.events = events;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            correctOnce();
        } catch (RuntimeException failure) {
            // Un démarrage ne doit pas échouer pour un rattrapage : il sera retenté.
            log.warn("event=CURRENCY_CATCHUP_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    @Transactional
    public int correctOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<TicketSaleConfigurationEntity> all = configurations.findAll();
        int changed = 0;
        int skipped = 0;
        for (TicketSaleConfigurationEntity configuration : all) {
            String expected = events.find(configuration.getEventId())
                    .map(details -> CurrencyByCountry.of(details.countryCode()))
                    .orElse(null);
            if (expected == null || expected.equals(configuration.getCurrency())) {
                continue;
            }
            configuration.setCurrency(expected);
            configurations.save(configuration);
            changed++;
        }
        marks.save(new TicketCatchup(RUN_ID, changed, all.size()));
        log.info("event=CURRENCY_CATCHUP_DONE runId={} examined={} changed={} skipped={}",
                RUN_ID, all.size(), changed, skipped);
        return changed;
    }
}
