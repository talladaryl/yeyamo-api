package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.yeyamo_mobile.api.booking_service.domain.*;
import jakarta.persistence.*;

@Entity
@Table(name = "activity_slots")
public class ActivitySlotEntity {

    @Id
    private UUID id;

    @Column(name = "activity_id", nullable = false, length = 120)
    private String activityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "activity_type", nullable = false, length = 20)
    private ActivityType activityType = ActivityType.ACTIVITY;

    @Column(name = "place_id")
    private UUID placeId;

    /**
     * L'offre reservable a laquelle ce creneau appartient.
     *
     * <p>Nul pour les creneaux d'experience et pour les creneaux d'activite crees
     * avant P5 : ceux-la gardent exactement leur comportement, prix compris.</p>
     */
    @Column(name = "offer_id")
    private UUID offerId;

    @Column(name = "owner_user_id", nullable = false, length = 120)
    private String ownerUserId;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(nullable = false)
    private int capacity;

    @Column(name = "reserved_count", nullable = false)
    private int reservedCount;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "is_paid", nullable = false)
    private boolean isPaid;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "country_code", length = 2)
    private String countryCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SlotStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    public static ActivitySlotEntity create(String activity, String owner, Instant start, Instant end, int capacity, BigDecimal price, String currency) {
        return create(activity, owner, start, end, capacity, price, currency, null, null);
    }

    public static ActivitySlotEntity create(String activity, String owner, Instant start, Instant end, int capacity, BigDecimal price, String currency, String country) {
        return create(activity, owner, start, end, capacity, price, currency, country, null);
    }

    public static ActivitySlotEntity create(String activity, String owner, Instant start, Instant end, int capacity, BigDecimal price, String currency, String country, UUID placeId) {
        return create(activity, owner, start, end, capacity, price != null && price.signum() > 0, price, currency, country, placeId);
    }

    public static ActivitySlotEntity create(String activity, String owner, Instant start, Instant end, int capacity, boolean isPaid, BigDecimal amount, String currency, String country, UUID placeId) {
        return create(activity, ActivityType.ACTIVITY, owner, start, end, capacity, isPaid, amount, currency, country, placeId);
    }

    public static ActivitySlotEntity create(String activity, ActivityType activityType, String owner, Instant start, Instant end, int capacity, boolean isPaid, BigDecimal amount, String currency, String country, UUID placeId) {
        if (activity == null || activity.isBlank() || owner == null || owner.isBlank() || start == null || end == null || !end.isAfter(start) || capacity < 1 || currency == null || currency.length() != 3) {
            throw new BookingException("INVALID_SLOT", "Invalid activity slot");
        }
        if (isPaid && (amount == null || amount.signum() <= 0 || amount.scale() > 2)) {
            throw new BookingException("INVALID_ACTIVITY_PRICING", "A paid activity requires a positive amount");
        }
        var e = new ActivitySlotEntity();
        e.id = UUID.randomUUID();
        e.activityId = activity;
        e.activityType = activityType == null ? ActivityType.ACTIVITY : activityType;
        e.placeId = placeId;
        e.ownerUserId = owner;
        e.startsAt = start;
        e.endsAt = end;
        e.capacity = capacity;
        e.isPaid = isPaid;
        e.amount = (isPaid ? amount : BigDecimal.ZERO).setScale(2);
        e.unitPrice = e.amount;
        e.currency = currency.toUpperCase(Locale.ROOT);
        e.countryCode = country == null ? null : country.toUpperCase(Locale.ROOT);
        e.status = SlotStatus.OPEN;
        e.createdAt = Instant.now();
        e.updatedAt = e.createdAt;
        return e;
    }

    public void reserve(int quantity) {
        if (status != SlotStatus.OPEN || startsAt.isBefore(Instant.now()) || quantity < 1 || reservedCount + quantity > capacity) {
            throw new BookingException("SLOT_UNAVAILABLE", "Not enough availability");
        }
        reservedCount += quantity;
        updatedAt = Instant.now();
    }

    public void release(int quantity) {
        reservedCount = Math.max(0, reservedCount - quantity);
        updatedAt = Instant.now();
    }

    public void close() {
        status = SlotStatus.CLOSED;
        updatedAt = Instant.now();
    }

    /**
     * Rouvre un creneau ferme, s'il est encore a venir.
     *
     * <p>Rouvrir un creneau passe n'aurait aucun effet utile : {@code reserve} le
     * refuserait de toute facon, et l'afficher comme ouvert tromperait l'explorateur.</p>
     */
    public void reopen() {
        if (!startsAt.isAfter(Instant.now())) {
            throw new BookingException("SLOT_PAST", "Un creneau passe ne se rouvre pas");
        }
        status = SlotStatus.OPEN;
        updatedAt = Instant.now();
    }

    /**
     * Change la capacite, jamais sous ce qui est deja reserve.
     *
     * <p>La base porte deja {@code CHECK(reserved_count <= capacity)} : descendre sous
     * les reservations echouerait a l'ecriture avec un message illisible. Le refus est
     * donc nomme ici.</p>
     */
    public void changeCapacity(int newCapacity) {
        if (newCapacity < 1) {
            throw new BookingException("INVALID_SLOT", "La capacite vaut au moins 1");
        }
        if (newCapacity < reservedCount) {
            throw new BookingException("SLOT_CAPACITY_BELOW_RESERVED",
                    "La capacite ne peut pas descendre sous les " + reservedCount + " places deja reservees");
        }
        capacity = newCapacity;
        updatedAt = Instant.now();
    }

    /** Rattache le creneau a son offre, a la creation. */
    public void attachOffer(UUID offerId) {
        this.offerId = offerId;
        updatedAt = Instant.now();
    }

    public int available() {
        return capacity - reservedCount;
    }

    public UUID getId() {
        return id;
    }

    public String getActivityId() {
        return activityId;
    }

    public ActivityType getActivityType() {
        return activityType;
    }

    public UUID getPlaceId() {
        return placeId;
    }

    public void setPlaceId(UUID placeId) {
        this.placeId = placeId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public int getCapacity() {
        return capacity;
    }

    public int getReservedCount() {
        return reservedCount;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public boolean isPaid() {
        return isPaid;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public SlotStatus getStatus() {
        return status;
    }

    public UUID getOfferId() {
        return offerId;
    }
}
