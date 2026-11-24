package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "payment.aggregator")
public class HrSkillsPayProperties {

    /**
     * {@code sandbox} ou {@code live}. La configuration de base vaut
     * {@code sandbox} : {@code live} ne s'obtient que par variable
     * d'environnement, en production.
     *
     * <p>En {@code live}, {@code AggregatorModeGuard} refuse le demarrage si une
     * cle manque ou si l'adresse n'est pas en {@code https://}.</p>
     */
    private String mode = "sandbox";

    private String baseUrl = "";
    private String keyA = "";
    private String keyB = "";
    private String webhookSecret = "";
    /** JSON capability map, e.g. {"CM":["mtn","orange"]}; deployment-owned. */
    private String cashInCapabilities = "";

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    /** Vrai pour le seul mode {@code live} ; toute autre valeur est un bac a sable. */
    public boolean isLive() { return "live".equalsIgnoreCase(mode == null ? "" : mode.trim()); }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getKeyA() { return keyA; }
    public void setKeyA(String keyA) { this.keyA = keyA; }

    public String getKeyB() { return keyB; }
    public void setKeyB(String keyB) { this.keyB = keyB; }

    public String getWebhookSecret() { return webhookSecret; }
    public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }

    public String getCashInCapabilities() { return cashInCapabilities; }
    public void setCashInCapabilities(String cashInCapabilities) { this.cashInCapabilities = cashInCapabilities; }
}
