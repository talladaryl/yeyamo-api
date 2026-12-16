package com.yeyamo_mobile.api.discovery_service.application.port;

/** Budget guard for billed address searches. Implementations throw GeoLimitReachedException. */
public interface GeoRequestLimiterPort {
    /** Counts one request for this caller and rejects it beyond the per-minute allowance. */
    void checkUser(String userId);

    /** Counts one provider call and rejects it beyond the global daily allowance. */
    void checkDailyBudget();

    /**
     * Le quota d'itineraires par appelant et par minute (C6 R1).
     *
     * <p>Budget distinct de celui de la recherche d'adresse : un itineraire est
     * facture a un autre tarif, et un ecran de carte peut en demander en boucle
     * si un effet de bord lui en donne l'occasion. Vingt par minute suffisent a
     * un usage reel et arretent net une boucle.</p>
     */
    void checkRouteUser(String userId);

    /** Le plafond quotidien global d'itineraires, contre la facture. */
    void checkRouteDailyBudget();
}
