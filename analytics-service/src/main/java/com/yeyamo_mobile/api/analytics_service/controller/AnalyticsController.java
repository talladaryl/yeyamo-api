package com.yeyamo_mobile.api.analytics_service.controller;

import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.data.domain.*;

import com.yeyamo_mobile.api.analytics_service.config.CallerPartnerResolver;
import com.yeyamo_mobile.api.analytics_service.dto.AnalyticsDashboardResponse;
import com.yeyamo_mobile.api.analytics_service.dto.PartnerDashboardSummary;
import com.yeyamo_mobile.api.analytics_service.dto.PlacePopularitySummary;
import com.yeyamo_mobile.api.analytics_service.models.AnalyticsEventLog;
import com.yeyamo_mobile.api.analytics_service.models.KpiHistory;
import com.yeyamo_mobile.api.analytics_service.models.PartnerAnalytics;
import com.yeyamo_mobile.api.analytics_service.models.PlacePopularity;
import com.yeyamo_mobile.api.analytics_service.models.RegionActivity;
import com.yeyamo_mobile.api.analytics_service.models.UserEngagement;
import com.yeyamo_mobile.api.analytics_service.service.AnalyticsQueryService;
import com.yeyamo_mobile.api.analytics_service.service.AnalyticsEventLogQueryService;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {
    private final AnalyticsQueryService service;
    private final AnalyticsEventLogQueryService eventLogQueries;
    private final CallerPartnerResolver callerPartner;

    public AnalyticsController(AnalyticsQueryService service,AnalyticsEventLogQueryService eventLogQueries,
            CallerPartnerResolver callerPartner) {
        this.service = service;
        this.eventLogQueries = eventLogQueries;
        this.callerPartner = callerPartner;
    }

    @GetMapping("/admin/dashboard")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    @Operation(summary = "Global administration analytics dashboard")
    public AnalyticsDashboardResponse adminDashboard() {
        return service.adminDashboard();
    }

    @GetMapping("/kpis")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public List<KpiHistory> latestKpis() {
        return service.latestKpis();
    }

    @GetMapping("/kpis/{kpiName}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public List<AnalyticsQueryService.KpiPoint> kpiHistory(@PathVariable String kpiName,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue="day") String granularity,
            @RequestParam(defaultValue="Africa/Douala") String timezone) {
        return service.kpiHistory(kpiName, from, to,granularity,timezone);
    }

    @GetMapping("/event-logs")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public Page<AnalyticsEventLog> eventLogs(@RequestParam(required=false)String eventType,
            @RequestParam(required=false)String userId,@RequestParam(required=false)String service,
            @RequestParam(required=false)String correlationId,
            @RequestParam(required=false)Instant from,@RequestParam(required=false)Instant to,
            Pageable pageable) {
        return eventLogQueries.search(eventType,userId,service,correlationId,from,to,pageable);
    }

    @GetMapping("/regions/{regionId}/activity")
    public List<RegionActivity> regionActivity(@PathVariable String regionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.regionActivity(regionId, from, to);
    }

    /**
     * Le tableau de bord du partenaire APPELANT (G4 R76).
     *
     * <p>Aucun identifiant de partenaire dans la requete : il est lu dans le
     * jeton. Un compte sans dossier partenaire recoit 404, pas un tableau a
     * zero -- un zero affirmerait qu'il n'a rien vendu, alors que la verite est
     * qu'il n'a pas de dossier.</p>
     */
    @GetMapping("/partners/me/dashboard")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Dashboard of the calling partner, scoped by the bearer token")
    public ResponseEntity<PartnerDashboardSummary> myPartnerDashboard(Authentication authentication,
            @RequestParam(defaultValue = "30") @Min(1) @Max(366) int periodDays) {
        return callerPartner.partnerId(authentication)
                .map(partnerId -> ResponseEntity.ok(service.partnerDashboardSummary(partnerId, periodDays)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/partners/{partnerId}/dashboard")
    @PreAuthorize("@analyticsAccess.canReadPartner(authentication,#partnerId)")
    public List<PartnerAnalytics> partnerDashboard(@PathVariable UUID partnerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.partnerDashboard(partnerId, from, to);
    }

    @GetMapping("/places/popular")
    public List<PlacePopularitySummary> popularPlaces(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return service.popularPlaces(from, to, limit);
    }

    @GetMapping("/places/{placeId}/popularity")
    public List<PlacePopularity> placePopularity(@PathVariable UUID placeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.placePopularity(placeId, from, to);
    }

    @GetMapping("/users/{userId}/engagement")
    @PreAuthorize("@analyticsAccess.canReadUser(authentication,#userId)")
    public List<UserEngagement> userEngagement(@PathVariable String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.userEngagement(userId, from, to);
    }
}
