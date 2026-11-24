package com.yeyamo_mobile.api.ads_delivery_service.application;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.ads_delivery_service.infrastructure.persistence.SpringDataAdDeliveryRecordRepository;

/**
 * L'anonymisation des diffusions publicitaires d'un compte supprime.
 *
 * <p>Les lignes et les comptages restent : ils servent aux statistiques et a la
 * facturation des annonceurs, qui ont paye pour des impressions reelles. Seul
 * l'identifiant de la personne part. {@code user_id} est deja nullable dans la
 * migration V1, donc rien a lever.</p>
 *
 * <p>Aucun masquage : une diffusion n'est jamais montree a un tiers.</p>
 *
 * <p>Rejouable : la mise a jour ne porte que sur les lignes qui ont encore
 * l'identifiant, donc un second passage n'en trouve plus aucune.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final SpringDataAdDeliveryRecordRepository deliveries;

    public AccountLifecycleService(SpringDataAdDeliveryRecordRepository deliveries) {
        this.deliveries = Objects.requireNonNull(deliveries,
                "SpringDataAdDeliveryRecordRepository est requis");
    }

    @Transactional
    public int erase(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int anonymised = deliveries.anonymiseByUserId(userId);
        log.info("event=ADS_ACCOUNT_ANONYMISED records={}", anonymised);
        return anonymised;
    }
}
