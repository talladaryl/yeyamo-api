package com.yeyamo_mobile.api.analytics_service.models;

import java.time.LocalDateTime;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import com.yeyamo_mobile.api.analytics_service.enums.AnalyticsEventStatus;

import lombok.Getter;
import lombok.Setter;

@Document(indexName = "analytics_event_logs")
@Getter
@Setter
public class AnalyticsEventLog {

    @Id
    private UUID id = UUID.randomUUID();

    /** Filtre d'egalite : findByEventId. */
    @Field(type = FieldType.Keyword)
    private UUID eventId;
    private String eventType;
    private String userId;
    private String service;
    private String correlationId;
    private java.time.Instant occurredAt;
    /** Trie par findTop50ByOrderByProcessedAtDesc. Fraction a 3 chiffres : les
     * nanosecondes de LocalDateTime.now() sont tronquees, pas refusees. */
    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second_millis)
    private LocalDateTime processedAt = LocalDateTime.now();
    private AnalyticsEventStatus status;
}
