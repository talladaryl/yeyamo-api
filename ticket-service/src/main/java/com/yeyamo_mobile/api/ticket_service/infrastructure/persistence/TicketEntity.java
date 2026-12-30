package com.yeyamo_mobile.api.ticket_service.infrastructure.persistence;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tickets")
public class TicketEntity {
    
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    
    @Column(name = "order_id", nullable = false)
    private UUID orderId;
    
    @Column(name = "event_id", nullable = false)
    private String eventId;
    
    @Column(name = "ticket_type_id", nullable = false)
    private UUID ticketTypeId;
    
    @Column(name = "owner_user_id", nullable = false)
    private String ownerUserId;
    
    @Column(name = "serial_number", nullable = false, unique = true, length = 100)
    private String serialNumber;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private TicketStatus status = TicketStatus.PENDING_PAYMENT;
    
    @Column(name = "issued_at")
    private Instant issuedAt;
    
    /**
     * Celui qui a OBTENU le billet, distinct du titulaire courant (T2-C 9.1).
     *
     * <p>{@code ownerUserId} designe le TITULAIRE COURANT -- celui que le controle
     * a l'entree lit -- et ne change pas de sens. Ce champ-ci garde l'acheteur
     * d'origine, pour qu'un transfert puisse repondre a deux questions
     * distinctes : qui a paye, qui entre.</p>
     *
     * <p>Nullable en base pour que la migration {@code V9} remplisse les lignes
     * existantes sans valeur imposee ; {@link #purchaserUserId()} retombe sur le
     * titulaire, ce qui est exact tant qu'aucun transfert n'a eu lieu.</p>
     */
    @Column(name = "purchaser_user_id", length = 120)
    private String purchaserUserId;

    /**
     * La version du QR, incrementee a chaque changement de titulaire (T2-C 9.1).
     *
     * <p>Le mecanisme actuel remplace deja la ligne de
     * {@code ticket_qr_credentials} a chaque generation, donc l'ancien jeton
     * n'est plus trouve et le scan le refuse. Cette version rend l'invalidation
     * AUDITABLE : elle est portee par la revendication {@code ver} du jeton et
     * comparee a celle du billet, et elle dit combien de fois le billet a change
     * de main.</p>
     *
     * <p>Vaut {@code 1} pour tout billet existant, comme la revendication des
     * jetons deja emis : aucun QR existant n'est invalide.</p>
     */
    @Column(name = "qr_version")
    private Integer qrVersion;

    public String getPurchaserUserId() { return purchaserUserId; }
    public void setPurchaserUserId(String value) { this.purchaserUserId = value; }

    /** L'acheteur, jamais nul : le titulaire a defaut, exact avant tout transfert. */
    public String purchaserUserId() {
        return purchaserUserId != null ? purchaserUserId : ownerUserId;
    }

    public Integer getQrVersion() { return qrVersion; }
    public void setQrVersion(Integer value) { this.qrVersion = value; }

    /** La version du QR, jamais nulle : {@code 1} a defaut. */
    public int qrVersion() {
        return qrVersion != null ? qrVersion : 1;
    }

    /**
     * Quand le rappel J-2 a ete envoye pour ce billet (T2-C 8.2).
     *
     * <p>Sert de marquage ET de verrou : la tache ne pose la valeur que par un
     * {@code UPDATE ... WHERE reminder_sent_at IS NULL}, qui ne modifie une ligne
     * que pour la premiere instance qui l'execute. Deux instances, ou un
     * redemarrage au milieu du traitement, n'envoient donc jamais deux fois le
     * meme rappel.</p>
     */
    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant value) { this.reminderSentAt = value; }

    @Column(name = "used_at")
    private Instant usedAt;
    
    @Column(name = "cancelled_at")
    private Instant cancelledAt;
    
    @Column(name = "refunded_at")
    private Instant refundedAt;
    
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    
    /**
     * La version d'accès concurrent. <strong>Nulle à la construction</strong> (G0.1).
     *
     * <p><strong>Pourquoi ce détail compte.</strong> Spring Data décide « neuve ou
     * pas » dans {@code JpaMetamodelEntityInformation.isNew} : quand l'entité
     * porte un {@code @Version} d'un type OBJET, la réponse est
     * {@code version == null} — l'identifiant n'est plus regardé du tout. Avec
     * {@code = 0L}, la version n'était jamais nulle, l'entité passait donc
     * toujours pour ancienne, et {@code save()} appelait {@code merge} au lieu de
     * {@code persist}.</p>
     *
     * <p><strong>Ce que cela coûtait réellement, et ce que cela ne coûtait pas.</strong>
     * Ici l'identifiant est nul à la construction, et Hibernate traite alors le
     * {@code merge} comme un {@code persist} : l'émission d'un billet fonctionnait,
     * au prix d'une copie inutile à chaque billet. Ce n'était donc PAS la cause des
     * 500 de la recette — celle-là demande un identifiant NON nul, et c'est l'outbox
     * qui était dans ce cas. Mais c'était un piège armé : le jour où quelqu'un pose
     * l'identifiant d'un billet, comme le code de l'outbox le faisait, la même
     * {@code StaleObjectStateException} tombe. Hibernate pose la valeur initiale
     * lui-même à l'insertion, et la colonne porte {@code DEFAULT 0} : rien ne
     * dépend de cet initialiseur.</p>
     */
    @Version
    @Column(nullable = false)
    private Long version;
    
    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
    }
    
    public boolean isValid() {
        return status == TicketStatus.VALID;
    }
    
    public boolean isUsed() {
        return status == TicketStatus.USED;
    }
    
    public void markAsUsed() {
        if (!isValid()) {
            throw new IllegalStateException("Cannot use ticket with status: " + status);
        }
        this.status = TicketStatus.USED;
        this.usedAt = Instant.now();
    }
    
    public void cancel() {
        if (isUsed()) {
            throw new IllegalStateException("Cannot cancel used ticket");
        }
        this.status = TicketStatus.CANCELLED;
        this.cancelledAt = Instant.now();
    }
    
    public void refund() {
        this.status = TicketStatus.REFUNDED;
        this.refundedAt = Instant.now();
    }
    
    // Getters and Setters
    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    
    public UUID getOrderId() { return orderId; }
    public void setOrderId(UUID orderId) { this.orderId = orderId; }
    
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    
    public UUID getTicketTypeId() { return ticketTypeId; }
    public void setTicketTypeId(UUID ticketTypeId) { this.ticketTypeId = ticketTypeId; }
    
    public String getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(String ownerUserId) { this.ownerUserId = ownerUserId; }
    
    public String getSerialNumber() { return serialNumber; }
    public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }
    
    public TicketStatus getStatus() { return status; }
    public void setStatus(TicketStatus status) { this.status = status; }
    
    public Instant getIssuedAt() { return issuedAt; }
    public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
    
    public Instant getUsedAt() { return usedAt; }
    public void setUsedAt(Instant usedAt) { this.usedAt = usedAt; }
    
    public Instant getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(Instant cancelledAt) { this.cancelledAt = cancelledAt; }
    
    public Instant getRefundedAt() { return refundedAt; }
    public void setRefundedAt(Instant refundedAt) { this.refundedAt = refundedAt; }
    
    public Instant getCreatedAt() { return createdAt; }
    
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
