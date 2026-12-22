package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import java.math.BigDecimal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.ticket_service.application.FeeSchedule;

/**
 * Le barème, lu par l'application pour annoncer au partenaire ce qu'il recevra.
 * L'acheteur, lui, paie exactement le prix affiché.
 */
@RestController
@RequestMapping("/api/v1/tickets")
public class FeeScheduleController {
    private final FeeSchedule fees;

    /** CP 4.1. Faux en V1 : voir {@code yeyamo.payments.enabled} dans cloud-conf. */
    private final boolean paidTicketsEnabled;

    public FeeScheduleController(FeeSchedule fees,
            @Value("${yeyamo.payments.enabled:false}") boolean paidTicketsEnabled) {
        this.fees = fees;
        this.paidTicketsEnabled = paidTicketsEnabled;
    }

    @GetMapping("/fees")
    public FeeResponse fees() {
        return new FeeResponse(fees.platformRate(), fees.providerRate(), fees.totalRate(),
                FeeSchedule.MINIMUM_PAID_PRICE, "XAF", paidTicketsEnabled);
    }

    /**
     * {@code buyerSurchargeRate} vaut zéro et le dit explicitement : l'acheteur ne
     * paie aucun frais ajouté.
     *
     * @param paidTicketsEnabled CP 4.1. Champ AJOUTÉ : dit à l'application si un
     *   type de billet payant peut être créé. Elle n'a ainsi rien à deviner, et le
     *   jour où les paiements s'ouvrent, l'écran suit sans nouvelle version du
     *   mobile — c'est ce qui évite un drapeau de plus côté application.
     */
    public record FeeResponse(BigDecimal platformRate, BigDecimal providerRate, BigDecimal totalDeductedRate,
            BigDecimal minimumPaidPrice, String currency, boolean paidTicketsEnabled) {
        public BigDecimal buyerSurchargeRate() {
            return BigDecimal.ZERO;
        }
    }
}
