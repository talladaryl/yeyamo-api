package com.yeyamo_mobile.api.ticket_service.application;

import java.math.BigDecimal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Les parametres du transfert de billet, LUS mais inutilises (T2-C 9.2).
 *
 * <p>Aucun ecran, aucun endpoint public de transfert ni de revente n'existe en
 * V1. Ces parametres sont declares maintenant pour que le jour ou la
 * fonctionnalite s'ouvre, elle n'ait besoin ni d'une nouvelle variable
 * d'environnement a deployer, ni d'une migration : seul {@code enabled} passe a
 * vrai.</p>
 *
 * <p>{@code feePercent} vaut 5 par defaut. Il est enregistre AU MOMENT de chaque
 * transfert dans {@code ticket_transfers.fee_percent} : le parametre peut
 * changer, mais ce qui a ete preleve ne doit pas se reecrire.</p>
 *
 * <p>{@code enabled} est faux, et aucun code ne le lit encore. Un test verifie
 * qu'il n'existe aucune route de transfert : c'est le drapeau ET l'absence de
 * route qui ferment la fonctionnalite, pas l'un des deux seulement.</p>
 */
@ConfigurationProperties(prefix = "ticket.transfer")
public record TicketTransferProperties(Boolean enabled, BigDecimal feePercent) {

    /** Les defauts : ferme, et 5 % si jamais il s'ouvrait. */
    public TicketTransferProperties {
        enabled = enabled != null && enabled;
        feePercent = feePercent == null ? new BigDecimal("5") : feePercent;
        if (feePercent.signum() < 0 || feePercent.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalStateException("TICKET_TRANSFER_FEE_PERCENT must be between 0 and 100");
        }
    }

    /** Vrai seulement si la configuration l'autorise explicitement. */
    public boolean transferEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
