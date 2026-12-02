package com.yeyamo_mobile.api.analytics_service.models;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import lombok.Getter;
import lombok.Setter;

/**
 * L'historique des KPI, dans l'index {@code kpi_history}.
 *
 * <p><strong>Pourquoi ces annotations existent.</strong> Sans elles, aucune cartographie
 * n'est declaree a la creation de l'index. Tant qu'il est vide, OpenSearch n'a donc aucun
 * champ, et le premier tri echoue : {@code No mapping found for [statDate] in order to
 * sort on} -- constate en production le 2 decembre 2026 sur
 * {@code GET /api/v1/analytics/admin/dashboard}, qui repondait 500.</p>
 *
 * <p>La cartographie dynamique ne sauve pas la situation : elle ne se declenche qu'a la
 * premiere ecriture, et elle donnerait a {@code statDate} le type {@code text} plus un
 * sous-champ {@code keyword} -- un tri lexicographique sur une chaine, pas sur une date.
 * Les annotations sont donc declaratives, pas cosmetiques.</p>
 *
 * <p>Les champs annotes sont exactement ceux que {@code KpiHistoryRepository} trie ou
 * filtre : {@code findByKpiNameAndStatDateBetweenOrderByStatDateDesc} et
 * {@code findTop20ByOrderByCalculatedAtDesc}.</p>
 */
@Document(indexName = "kpi_history")
@Getter
@Setter
public class KpiHistory {

    @Id
    private UUID id = UUID.randomUUID();

    /** Filtre d'egalite exacte. {@code Keyword} et non {@code Text} : pas d'analyse. */
    @Field(type = FieldType.Keyword)
    private String kpiName;

    /** Trie et filtre en plage. {@code date} = {@code uuuu-MM-dd}, sans heure. */
    @Field(type = FieldType.Date, format = DateFormat.date)
    private LocalDate statDate;

    private Map<String, Object> kpiValue = new LinkedHashMap<>();

    @Field(type = FieldType.Keyword)
    private String eventType;

    /**
     * Trie par {@code findTop20ByOrderByCalculatedAtDesc}.
     *
     * <p>{@code date_hour_minute_second_millis} vaut {@code uuuu-MM-dd'T'HH:mm:ss.SSS}
     * dans spring-data-elasticsearch 6.1.0 -- verifie dans l'enumeration
     * {@code DateFormat} de la bibliotheque, et non suppose.</p>
     *
     * <p>{@code LocalDateTime.now()} porte des nanosecondes sur un JDK 21. Le motif
     * {@code SSS} est une fraction de seconde a 3 chiffres, qui <strong>tronque</strong>
     * les digits supplementaires sans lever : la valeur ecrite est donc la milliseconde,
     * ce qui suffit pour trier 20 lignes de KPI. Un format a la nanoseconde
     * ({@code strict_date_optional_time_nanos}) serait plus fidele mais inutile ici, et
     * il rendrait l'index incompatible avec celui que la production porte deja.</p>
     */
    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second_millis)
    private LocalDateTime calculatedAt = LocalDateTime.now();

    private UUID entityId;

    @Field(type = FieldType.Keyword)
    private String entityType;
    private java.util.Set<UUID> appliedEventIds = new java.util.LinkedHashSet<>();
    @Version
    private Long version;

    public boolean increment(UUID eventId, long delta) {
        if (!appliedEventIds.add(eventId)) {
            return false;
        }
        long current = ((Number) kpiValue.getOrDefault("count", 0L)).longValue();
        kpiValue.put("count", Math.max(0, current + delta));
        calculatedAt = LocalDateTime.now();
        return true;
    }
}
