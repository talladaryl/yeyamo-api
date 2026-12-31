package com.yeyamo_mobile.api.analytics_service.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import com.yeyamo_mobile.api.analytics_service.dto.AnalyticsDashboardResponse;
import com.yeyamo_mobile.api.analytics_service.dto.PartnerDashboardSummary;
import com.yeyamo_mobile.api.analytics_service.dto.PlacePopularitySummary;
import com.yeyamo_mobile.api.analytics_service.models.AnalyticsEventLog;
import com.yeyamo_mobile.api.analytics_service.models.KpiHistory;
import com.yeyamo_mobile.api.analytics_service.models.PartnerAnalytics;
import com.yeyamo_mobile.api.analytics_service.models.PlacePopularity;
import com.yeyamo_mobile.api.analytics_service.models.RegionActivity;
import com.yeyamo_mobile.api.analytics_service.models.UserEngagement;
import com.yeyamo_mobile.api.analytics_service.repository.AnalyticsEventLogRepository;
import com.yeyamo_mobile.api.analytics_service.repository.KpiHistoryRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerAnalyticsRepository;
import com.yeyamo_mobile.api.analytics_service.repository.PlacePopularityRepository;
import com.yeyamo_mobile.api.analytics_service.repository.RegionActivityRepository;
import com.yeyamo_mobile.api.analytics_service.repository.UserEngagementRepository;

@Service
public class AnalyticsQueryService {
    private final int maxRangeDays;
    private final KpiHistoryRepository kpis;
    private final AnalyticsEventLogRepository eventLogs;
    private final RegionActivityRepository regions;
    private final PartnerAnalyticsRepository partners;
    private final PlacePopularityRepository places;
    private final UserEngagementRepository users;

    public AnalyticsQueryService(KpiHistoryRepository kpis, AnalyticsEventLogRepository eventLogs,
            RegionActivityRepository regions, PartnerAnalyticsRepository partners,
            PlacePopularityRepository places, UserEngagementRepository users,
            @Value("${analytics.query.max-range-days:366}") int maxRangeDays) {
        this.kpis = kpis;
        this.eventLogs = eventLogs;
        this.regions = regions;
        this.partners = partners;
        this.places = places;
        this.users = users;
        this.maxRangeDays = maxRangeDays;
    }

    public AnalyticsDashboardResponse adminDashboard() {
        LocalDate today = LocalDate.now();
        return new AnalyticsDashboardResponse(kpis.findTop20ByOrderByCalculatedAtDesc(),
                popularPlaces(today.minusDays(29), today, 20));
    }

    public List<KpiHistory> latestKpis() {
        return kpis.findTop20ByOrderByCalculatedAtDesc();
    }

    public List<KpiHistory> kpiHistory(String kpiName, LocalDate from, LocalDate to) {
        DateRange range = range(from, to, 30);
        return kpis.findByKpiNameAndStatDateBetweenOrderByStatDateDesc(kpiName, range.from(), range.to());
    }
    public List<KpiPoint> kpiHistory(String kpiName,LocalDate from,LocalDate to,String granularity,String timezone){
        ZoneId.of(timezone);String normalized=granularity.toLowerCase(java.util.Locale.ROOT);
        if(!java.util.Set.of("hour","day","week","month").contains(normalized))throw new IllegalArgumentException("Unsupported granularity");
        if("hour".equals(normalized))throw new IllegalArgumentException("Hourly granularity is unavailable for daily KPI storage");
        Map<LocalDate,Long> buckets=new java.util.TreeMap<>();
        for(KpiHistory row:kpiHistory(kpiName,from,to)){LocalDate bucket=switch(normalized){case"week"->row.getStatDate().with(java.time.DayOfWeek.MONDAY);case"month"->row.getStatDate().with(TemporalAdjusters.firstDayOfMonth());default->row.getStatDate();};Object raw=row.getKpiValue().getOrDefault("count",0);buckets.merge(bucket,raw instanceof Number number?number.longValue():0L,Long::sum);}
        return buckets.entrySet().stream().map(entry->new KpiPoint(entry.getKey(),entry.getValue(),normalized)).toList();
    }
    public record KpiPoint(LocalDate bucket,long value,String granularity){}

    public List<AnalyticsEventLog> eventLogs() {
        return eventLogs.findTop50ByOrderByProcessedAtDesc();
    }

    public List<RegionActivity> regionActivity(String regionId, LocalDate from, LocalDate to) {
        DateRange range = range(from, to, 30);
        return regions.findByRegionIdAndActivityDateBetweenOrderByActivityDateDesc(
                regionId, range.from(), range.to());
    }

    public List<PartnerAnalytics> partnerDashboard(UUID partnerId, LocalDate from, LocalDate to) {
        DateRange range = range(from, to, 30);
        return partners.findByPartnerIdAndStatDateBetweenOrderByStatDateDesc(partnerId, range.from(), range.to());
    }

    /** Le fuseau des journees : le meme que celui de la projection. */
    public static final ZoneId DASHBOARD_ZONE = ZoneId.of("Africa/Douala");

    /**
     * Les cinq indicateurs du tableau de bord partenaire, additionnes sur la
     * periode (G4 R76).
     *
     * <p>La periode est bornee en heure de Douala, le fuseau dans lequel la
     * projection a decoupe ses journees : lire en UTC decalait la borne d'un
     * jour.</p>
     *
     * @param periodDays le nombre de jours, 30 par defaut, borne par
     *        {@code analytics.query.max-range-days}
     */
    public PartnerDashboardSummary partnerDashboardSummary(UUID partnerId, int periodDays) {
        int days = Math.max(1, Math.min(periodDays <= 0 ? 30 : periodDays, maxRangeDays));
        LocalDate to = LocalDate.now(DASHBOARD_ZONE);
        LocalDate from = to.minusDays(days - 1L);
        long postViews = 0;
        long confirmedBookings = 0;
        long bookedGuests = 0;
        long ticketsIssued = 0;
        long scannedEntries = 0;
        BigDecimal due = BigDecimal.ZERO;
        for (PartnerAnalytics day : partners
                .findByPartnerIdAndStatDateBetweenOrderByStatDateDesc(partnerId, from, to)) {
            postViews += value(day.getTotalViews());
            confirmedBookings += value(day.getTotalBookings());
            bookedGuests += value(day.getTotalGuests());
            ticketsIssued += value(day.getTotalTicketsIssued());
            scannedEntries += value(day.getTotalScannedEntries());
            due = due.add(day.getGrossBookingValue() == null ? BigDecimal.ZERO : day.getGrossBookingValue());
        }
        return new PartnerDashboardSummary(partnerId, from, to, days, DASHBOARD_ZONE.getId(),
                postViews, confirmedBookings, bookedGuests, due, "XAF", ticketsIssued, scannedEntries);
    }

    /*
     * Les trois compteurs ajoutes en G4 sont absents des documents ecrits avant
     * eux : OpenSearch rend alors `null`, et l'addition exploserait.
     */
    private static long value(Long counter) {
        return counter == null ? 0L : counter;
    }

    public List<PlacePopularitySummary> popularPlaces(LocalDate from, LocalDate to, int limit) {
        DateRange range = range(from, to, 30);
        int boundedLimit = Math.max(1, Math.min(limit, 100));
        Map<UUID, MutablePopularity> totals = new LinkedHashMap<>();
        for (PlacePopularity place : places.findByStatDateBetween(range.from(), range.to())) {
            totals.computeIfAbsent(place.getPlaceId(), ignored -> new MutablePopularity()).add(place);
        }
        return totals.entrySet().stream()
                .map(entry -> entry.getValue().summary(entry.getKey()))
                .sorted(Comparator.comparing(PlacePopularitySummary::popularityScore).reversed()
                        .thenComparing(PlacePopularitySummary::placeId))
                .limit(boundedLimit)
                .toList();
    }

    public List<PlacePopularity> placePopularity(UUID placeId, LocalDate from, LocalDate to) {
        DateRange range = range(from, to, 30);
        return places.findByPlaceIdAndStatDateBetweenOrderByStatDateDesc(placeId, range.from(), range.to());
    }

    public List<UserEngagement> userEngagement(String userId, LocalDate from, LocalDate to) {
        DateRange range = range(from, to, 30);
        return users.findByUserIdAndEngagementDateBetweenOrderByEngagementDateDesc(
                userId, range.from(), range.to());
    }

    private DateRange range(LocalDate from, LocalDate to, int defaultDays) {
        LocalDate resolvedTo = to == null ? LocalDate.now() : to;
        LocalDate resolvedFrom = from == null ? resolvedTo.minusDays(defaultDays - 1L) : from;
        if (resolvedFrom.isAfter(resolvedTo)) {
            throw new IllegalArgumentException("from must be before or equal to to");
        }
        if (ChronoUnit.DAYS.between(resolvedFrom, resolvedTo) >= maxRangeDays) {
            throw new IllegalArgumentException("Analytics range cannot exceed " + maxRangeDays + " days");
        }
        return new DateRange(resolvedFrom, resolvedTo);
    }

    private record DateRange(LocalDate from, LocalDate to) {
    }

    private static final class MutablePopularity {
        private BigDecimal score = BigDecimal.ZERO;
        private final List<Integer> values = new ArrayList<>(java.util.Collections.nCopies(7, 0));

        void add(PlacePopularity place) {
            score = score.add(place.getPopularityScore());
            add(0, place.getViews());
            add(1, place.getLikes());
            add(2, place.getComments());
            add(3, place.getShares());
            add(4, place.getCheckIns());
            add(5, place.getBookings());
            add(6, place.getPosts());
        }

        private void add(int index, Integer value) {
            values.set(index, values.get(index) + (value == null ? 0 : value));
        }

        PlacePopularitySummary summary(UUID placeId) {
            return new PlacePopularitySummary(placeId, score, values.get(0), values.get(1), values.get(2),
                    values.get(3), values.get(4), values.get(5), values.get(6));
        }
    }
}
