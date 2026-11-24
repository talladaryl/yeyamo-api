package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import java.math.BigDecimal;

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

    public FeeScheduleController(FeeSchedule fees) {
        this.fees = fees;
    }

    @GetMapping("/fees")
    public FeeResponse fees() {
        return new FeeResponse(fees.platformRate(), fees.providerRate(), fees.totalRate(),
                FeeSchedule.MINIMUM_PAID_PRICE, "XAF");
    }

    /**
     * {@code buyerSurchargeRate} vaut zéro et le dit explicitement : l'acheteur ne
     * paie aucun frais ajouté.
     */
    public record FeeResponse(BigDecimal platformRate, BigDecimal providerRate, BigDecimal totalDeductedRate,
            BigDecimal minimumPaidPrice, String currency) {
        public BigDecimal buyerSurchargeRate() {
            return BigDecimal.ZERO;
        }
    }
}
