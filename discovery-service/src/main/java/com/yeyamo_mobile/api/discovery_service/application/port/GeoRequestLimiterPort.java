package com.yeyamo_mobile.api.discovery_service.application.port;

/** Budget guard for billed address searches. Implementations throw GeoLimitReachedException. */
public interface GeoRequestLimiterPort {
    /** Counts one request for this caller and rejects it beyond the per-minute allowance. */
    void checkUser(String userId);

    /** Counts one provider call and rejects it beyond the global daily allowance. */
    void checkDailyBudget();
}
