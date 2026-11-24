package com.yeyamo_mobile.api.ticket_service.application;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Le barème des frais.
 *
 * <p>L'acheteur paie <strong>le prix fixé par le partenaire</strong>, sans rien
 * d'ajouté. La commission YeYamo et les frais de l'agrégateur sont <strong>déduits</strong>
 * de ce que reçoit le partenaire. Aucun montant de reversement n'est calculé ni
 * stocké ici : ce barème sert à l'afficher au partenaire avant qu'il fixe son prix.</p>
 */
@Component
public class FeeSchedule {
    /** Prix minimal d'un billet payant, imposé par l'agrégateur. */
    public static final BigDecimal MINIMUM_PAID_PRICE = BigDecimal.valueOf(100);

    private final BigDecimal platformRate;
    private final BigDecimal providerRate;

    public FeeSchedule(@Value("${yeyamo.fees.platform-rate:0.03}") BigDecimal platformRate,
            @Value("${yeyamo.fees.provider-rate:0.015}") BigDecimal providerRate) {
        this.platformRate = platformRate;
        this.providerRate = providerRate;
    }

    public BigDecimal platformRate() {
        return platformRate;
    }

    public BigDecimal providerRate() {
        return providerRate;
    }

    /** La part retenue au total, soit 4,5 % avec le barème par défaut. */
    public BigDecimal totalRate() {
        return platformRate.add(providerRate);
    }

    /**
     * Ce que le partenaire reçoit pour un billet à ce prix, arrondi à l'entier
     * inférieur. C'est la valeur affichée sous le prix dans l'application.
     */
    public BigDecimal partnerShare(BigDecimal price) {
        if (price == null || price.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return price.multiply(BigDecimal.ONE.subtract(totalRate())).setScale(0, RoundingMode.FLOOR);
    }
}
