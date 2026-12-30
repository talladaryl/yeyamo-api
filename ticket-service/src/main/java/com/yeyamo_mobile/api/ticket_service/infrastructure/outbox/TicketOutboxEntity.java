package com.yeyamo_mobile.api.ticket_service.infrastructure.outbox;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * Une ligne d'outbox : un evenement a publier, ecrit dans la MEME transaction que
 * ce qu'il annonce.
 *
 * <p><strong>G0.1 -- pourquoi cette classe implemente {@code Persistable}.</strong>
 * Elle declarait {@code @GeneratedValue(strategy = GenerationType.UUID)} alors que
 * {@code OutboxService.publishEvent} POSE l'identifiant lui-meme, parce que le
 * meme UUID sert d'{@code eventId} et de {@code correlationId} dans l'enveloppe --
 * il doit donc etre connu AVANT l'ecriture. Spring Data lit {@code id != null},
 * conclut « cette entite n'est pas neuve » et appelle {@code merge} au lieu de
 * {@code persist}. Hibernate ne trouve pas la ligne, demande a
 * {@code EntityPersister.isTransient} si l'instance peut etre neuve, obtient
 * {@code FALSE} -- parce qu'un identifiant GENERE ne peut pas avoir ete pose a la
 * main -- et leve {@code StaleObjectStateException}. C'est la trace de la recette
 * du 30/12 : {@code DefaultMergeEventListener.entityIsDetached} sous
 * {@code SimpleJpaRepository.save}.</p>
 *
 * <p>La correction tient en deux gestes : l'identifiant est declare ASSIGNE, ce
 * qu'il est reellement, et {@code isNew()} le dit explicitement a Spring Data. On
 * evite ainsi le {@code merge} ET le {@code SELECT} inutile qu'il entraine a
 * chaque evenement publie.</p>
 */
@Entity
@Table(name = "ticket_outbox")
public class TicketOutboxEntity implements Persistable<UUID> {
    
    /*
     * PAS de @GeneratedValue : l'identifiant vient du code, et le declarer genere
     * est precisement ce qui faisait lever StaleObjectStateException.
     */
    @Id
    private UUID id;
    
    @Column(name = "aggregate_type", nullable = false, length = 100)
    private String aggregateType;
    
    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;
    
    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;
    
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;
    
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    
    @Column(name = "published_at")
    private Instant publishedAt;
    
    @Column(nullable = false, length = 50)
    private String status = "PENDING";
    
    /**
     * Neuve tant qu'elle n'a pas ete ecrite ni relue.
     *
     * <p>{@code @Transient} : ce drapeau ne va pas en base. Le publieur, lui,
     * RELIT les lignes en attente puis les enregistre a nouveau pour passer leur
     * statut -- {@code @PostLoad} le remet donc a faux, sans quoi cette
     * mise a jour deviendrait un {@code INSERT} en double.</p>
     */
    @Transient
    private boolean fresh = true;

    @Override
    public boolean isNew() {
        return fresh;
    }

    @PostPersist
    @PostLoad
    void written() {
        fresh = false;
    }

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
    }
    
    // Getters and Setters
    @Override
    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    
    public String getAggregateType() { return aggregateType; }
    public void setAggregateType(String aggregateType) { this.aggregateType = aggregateType; }
    
    public String getAggregateId() { return aggregateId; }
    public void setAggregateId(String aggregateId) { this.aggregateId = aggregateId; }
    
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    
    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }
    
    public Instant getCreatedAt() { return createdAt; }
    
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
