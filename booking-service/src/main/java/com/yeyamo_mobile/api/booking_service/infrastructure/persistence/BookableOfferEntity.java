package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.CancellationWindow;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;
import com.yeyamo_mobile.api.booking_service.domain.ProposedPlaceStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Une offre réservable : une activité ou une table.
 *
 * <p>Elle porte ce qui est <strong>commun à tous ses créneaux</strong> — le type, le
 * titre, les images, le lieu, le tarif et les règles — là où un créneau ne garde que
 * son horaire et sa capacité. Avant P5, booking-service n'avait aucune entité de ce
 * genre : {@code activity_slots.activity_id} était une chaîne libre, et le prix vivait
 * sur chaque créneau.</p>
 *
 * <p>{@code partnerId} et {@code ownerUserId} sont posés par le serveur depuis la
 * projection de statut du partenaire. Ils ne sont jamais lus dans le corps d'une
 * requête.</p>
 */
@Entity
@Table(name = "bookable_offers")
public class BookableOfferEntity {

    /** Plancher d'un montant payant, imposé par l'agrégateur de paiement. */
    public static final BigDecimal MINIMUM_PAID_PRICE = new BigDecimal("100");
    /** Nombre maximal d'images d'une offre. */
    public static final int MEDIA_MAXIMUM = 5;
    /** Bornes du taux d'acompte, en pourcentage entier. */
    public static final int DEPOSIT_RATE_MIN = 10;
    public static final int DEPOSIT_RATE_MAX = 50;
    public static final int DEPOSIT_RATE_DEFAULT = 20;
    /** Tolérance de retard par défaut d'une table, en minutes. */
    public static final int LATE_TOLERANCE_DEFAULT = 30;
    public static final int PARTY_SIZE_DEFAULT = 10;
    public static final int PARTY_SIZE_MAX = 20;
    public static final int TITLE_MIN = 3;
    public static final int TITLE_MAX = 120;
    public static final int DESCRIPTION_MAX = 5000;

    @Id
    private UUID id;

    @Column(name = "partner_id", nullable = false)
    private UUID partnerId;

    @Column(name = "owner_user_id", nullable = false, length = 120)
    private String ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfferKind kind;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "place_id")
    private UUID placeId;

    @Column(name = "location_name", length = 255)
    private String locationName;

    @Column(name = "location_address", length = 500)
    private String locationAddress;

    @Column(name = "location_latitude")
    private Double locationLatitude;

    @Column(name = "location_longitude")
    private Double locationLongitude;

    @Enumerated(EnumType.STRING)
    @Column(name = "proposed_place_status", length = 20)
    private ProposedPlaceStatus proposedPlaceStatus;

    @Column(name = "country_code", length = 2)
    private String countryCode;

    @Column(nullable = false, length = 3)
    private String currency;

    /** Prix par personne pour une activité, prix moyen par couvert pour une table. */
    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    /** Pourcentage entier, table payante seulement. */
    @Column(name = "deposit_rate")
    private Integer depositRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancellation_window", nullable = false, length = 20)
    private CancellationWindow cancellationWindow;

    @Column(name = "late_tolerance_minutes")
    private Integer lateToleranceMinutes;

    @Column(name = "max_party_size", nullable = false)
    private int maxPartySize;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfferStatus status;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected BookableOfferEntity() {}

    /**
     * Crée une offre en brouillon.
     *
     * <p>Les valeurs propres à une table ({@code depositRate},
     * {@code lateToleranceMinutes}) sont <strong>effacées</strong> pour une activité, et
     * l'acompte est effacé pour une table gratuite : un taux sur un prix nul ne veut
     * rien dire, et le garder en base ferait croire à une retenue possible.</p>
     */
    public static BookableOfferEntity draft(UUID partnerId, String ownerUserId, OfferKind kind, String title,
            String description, BigDecimal unitPrice, Integer depositRate, CancellationWindow window,
            Integer lateToleranceMinutes, Integer maxPartySize, String currency, String countryCode) {
        BookableOfferEntity offer = new BookableOfferEntity();
        offer.id = UUID.randomUUID();
        offer.partnerId = partnerId;
        offer.ownerUserId = ownerUserId;
        offer.kind = kind == null ? OfferKind.ACTIVITY : kind;
        offer.currency = currency == null || currency.isBlank() ? "XAF" : currency.toUpperCase(Locale.ROOT);
        offer.countryCode = countryCode == null ? null : countryCode.toUpperCase(Locale.ROOT);
        offer.status = OfferStatus.DRAFT;
        offer.createdAt = Instant.now();
        offer.updatedAt = offer.createdAt;
        offer.applyTitle(title, description);
        offer.applyPricing(unitPrice, depositRate);
        offer.applyRules(window, lateToleranceMinutes, maxPartySize);
        return offer;
    }

    /** Titre et description, aux bornes du cahier des charges. */
    public void applyTitle(String title, String description) {
        String trimmed = title == null ? "" : title.trim();
        if (trimmed.length() < TITLE_MIN || trimmed.length() > TITLE_MAX) {
            throw new BookingException("OFFER_TITLE_INVALID", "Le titre doit compter de 3 a 120 caracteres");
        }
        if (description != null && description.length() > DESCRIPTION_MAX) {
            throw new BookingException("OFFER_DESCRIPTION_TOO_LONG",
                    "La description ne peut pas depasser 5 000 caracteres");
        }
        this.title = trimmed;
        this.description = description == null || description.isBlank() ? null : description;
        touch();
    }

    /**
     * Tarif et acompte.
     *
     * <p>Un prix payant vaut au moins 100 FCFA : entre 1 et 99, aucun paiement mobile
     * n'aboutirait. Un prix nul rend l'offre gratuite et efface l'acompte.</p>
     */
    public void applyPricing(BigDecimal unitPrice, Integer depositRate) {
        BigDecimal price = unitPrice == null ? BigDecimal.ZERO : unitPrice.setScale(2, RoundingMode.UNNECESSARY);
        if (price.signum() < 0) {
            throw new BookingException("OFFER_PRICE_TOO_LOW", "Un prix ne peut pas etre negatif");
        }
        if (price.signum() > 0 && price.compareTo(MINIMUM_PAID_PRICE) < 0) {
            throw new BookingException("OFFER_PRICE_TOO_LOW", "Un prix payant est d'au moins 100 FCFA");
        }
        this.unitPrice = price;
        if (kind != OfferKind.TABLE || price.signum() == 0) {
            this.depositRate = null;
            touch();
            return;
        }
        int rate = depositRate == null ? DEPOSIT_RATE_DEFAULT : depositRate;
        if (rate < DEPOSIT_RATE_MIN || rate > DEPOSIT_RATE_MAX) {
            throw new BookingException("OFFER_DEPOSIT_RATE_INVALID",
                    "L'acompte doit etre compris entre 10 et 50 %");
        }
        this.depositRate = rate;
        touch();
    }

    /** Délai d'annulation, tolérance de retard et taille de groupe. */
    public void applyRules(CancellationWindow window, Integer lateToleranceMinutes, Integer maxPartySize) {
        this.cancellationWindow = window == null ? CancellationWindow.defaultFor(kind) : window;
        if (kind == OfferKind.TABLE) {
            int tolerance = lateToleranceMinutes == null ? LATE_TOLERANCE_DEFAULT : lateToleranceMinutes;
            if (tolerance != 15 && tolerance != 30) {
                throw new BookingException("OFFER_LATE_TOLERANCE_INVALID",
                        "La tolerance de retard est de 15 ou 30 minutes");
            }
            this.lateToleranceMinutes = tolerance;
        } else {
            this.lateToleranceMinutes = null;
        }
        int party = maxPartySize == null ? PARTY_SIZE_DEFAULT : maxPartySize;
        if (party < 1 || party > PARTY_SIZE_MAX) {
            throw new BookingException("OFFER_PARTY_SIZE_INVALID", "La taille de groupe va de 1 a 20");
        }
        this.maxPartySize = party;
        touch();
    }

    /** Rattache l'offre à un lieu publié, dont les champs ont déjà été relus. */
    public void attachPlace(UUID placeId, String name, String address, Double latitude, Double longitude) {
        this.placeId = placeId;
        this.locationName = name;
        this.locationAddress = address;
        if (latitude != null) this.locationLatitude = latitude;
        if (longitude != null) this.locationLongitude = longitude;
        this.proposedPlaceStatus = null;
        touch();
    }

    /**
     * Pose le lieu signalé par le partenaire.
     *
     * <p>L'offre est affichable tout de suite avec cette adresse ; seul le lieu attend
     * sa vérification.</p>
     */
    public void proposePlace(String name, String address, Double latitude, Double longitude) {
        this.placeId = null;
        this.locationName = name;
        this.locationAddress = address;
        this.locationLatitude = latitude;
        this.locationLongitude = longitude;
        this.proposedPlaceStatus = ProposedPlaceStatus.PENDING;
        touch();
    }

    public void applyPlaceDecision(UUID placeId, ProposedPlaceStatus decision) {
        this.proposedPlaceStatus = decision;
        if (decision != ProposedPlaceStatus.REJECTED && placeId != null) {
            this.placeId = placeId;
        }
        touch();
    }

    public void publish() {
        if (status == OfferStatus.ARCHIVED) {
            throw new BookingException("INVALID_OFFER_TRANSITION", "Une offre archivee ne se publie pas");
        }
        status = OfferStatus.PUBLISHED;
        if (publishedAt == null) publishedAt = Instant.now();
        touch();
    }

    public void unpublish() {
        if (status != OfferStatus.PUBLISHED) {
            throw new BookingException("INVALID_OFFER_TRANSITION", "Seule une offre publiee repasse en brouillon");
        }
        status = OfferStatus.DRAFT;
        touch();
    }

    public void archive() {
        status = OfferStatus.ARCHIVED;
        touch();
    }

    public void setCountryCode(String countryCode) {
        this.countryCode = countryCode == null ? null : countryCode.toUpperCase(Locale.ROOT);
        touch();
    }

    private void touch() {
        this.updatedAt = Instant.now();
    }

    /**
     * L'acompte, ou le prix total, dû pour un groupe.
     *
     * <p>Arrondi à l'entier <strong>supérieur</strong> et porté à 100 FCFA s'il est
     * positif et inférieur : un acompte de 40 FCFA ne serait pas encaissable, et
     * arrondir vers le bas ferait payer au partenaire la différence.</p>
     */
    public BigDecimal amountFor(int partySize) {
        if (unitPrice.signum() == 0 || partySize < 1) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal full = unitPrice.multiply(BigDecimal.valueOf(partySize));
        if (kind != OfferKind.TABLE || depositRate == null) {
            return full.setScale(2, RoundingMode.UNNECESSARY);
        }
        BigDecimal deposit = full.multiply(BigDecimal.valueOf(depositRate))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.CEILING);
        if (deposit.compareTo(MINIMUM_PAID_PRICE) < 0) {
            deposit = MINIMUM_PAID_PRICE;
        }
        return deposit.setScale(2);
    }

    public UUID getId() { return id; }
    public UUID getPartnerId() { return partnerId; }
    public String getOwnerUserId() { return ownerUserId; }
    public OfferKind getKind() { return kind; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public UUID getPlaceId() { return placeId; }
    public String getLocationName() { return locationName; }
    public String getLocationAddress() { return locationAddress; }
    public Double getLocationLatitude() { return locationLatitude; }
    public Double getLocationLongitude() { return locationLongitude; }
    public ProposedPlaceStatus getProposedPlaceStatus() { return proposedPlaceStatus; }
    public String getCountryCode() { return countryCode; }
    public String getCurrency() { return currency; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public Integer getDepositRate() { return depositRate; }
    public CancellationWindow getCancellationWindow() { return cancellationWindow; }
    public Integer getLateToleranceMinutes() { return lateToleranceMinutes; }
    public int getMaxPartySize() { return maxPartySize; }
    public OfferStatus getStatus() { return status; }
    public Instant getPublishedAt() { return publishedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
