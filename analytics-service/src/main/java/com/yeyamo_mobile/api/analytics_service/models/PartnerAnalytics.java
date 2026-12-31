package com.yeyamo_mobile.api.analytics_service.models;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import lombok.Getter;
import lombok.Setter;

@Document(indexName = "partner_analytics")
@Getter
@Setter
public class PartnerAnalytics {

    @Id
    private UUID id = UUID.randomUUID();

    /** Filtre d'egalite : findByPartnerIdAndStatDateBetweenOrderByStatDateDesc. */
    @Field(type = FieldType.Keyword)
    private UUID partnerId;

    /** Trie et filtre en plage par le meme appel. `date` = `uuuu-MM-dd`, sans heure. */
    @Field(type = FieldType.Date, format = DateFormat.date)
    private LocalDate statDate;
    private Long totalViews = 0L;
    private Long totalBookings = 0L;
    private Long totalReviews = 0L;
    private BigDecimal avgRating = BigDecimal.ZERO;
    private BigDecimal grossBookingValue = BigDecimal.ZERO;
    private Long totalCheckIns = 0L;
    /**
     * Le nombre de PERSONNES des reservations confirmees (G4 R76).
     *
     * <p>Distinct de {@code totalBookings}, qui compte les reservations : une
     * randonnee reservee pour trois personnes vaut une reservation et trois
     * personnes. Le tableau de bord affiche les deux, parce que le partenaire
     * prepare son accueil sur le second.</p>
     *
     * <p>Champ AJOUTE a un document existant. OpenSearch accepte un champ
     * nouveau sans migration ; les documents anterieurs ne le portent pas et
     * Java rend alors le defaut, zero.</p>
     */
    private Long totalGuests = 0L;
    /** Les billets emis, depuis {@code ticket.issued} (G4 R76). */
    private Long totalTicketsIssued = 0L;
    /**
     * Les entrees reellement scannees : {@code booking.checked_in} et
     * {@code ticket.validated} reunis (G4 R76).
     *
     * <p>Distinct de {@code totalCheckIns}, qui compte les check-ins SPONTANES
     * d'explorateurs sur un lieu ({@code interaction.checkin.created}) : ce
     * n'est pas une entree controlee et cela ne doit pas se melanger.</p>
     */
    private Long totalScannedEntries = 0L;
    private Set<UUID> appliedEventIds = new LinkedHashSet<>();
    @Version
    private Long version;

    /**
     * Ce qu'un evenement ajoute a une journee.
     *
     * <p>Un enregistrement plutot que neuf parametres positionnels : avec sept
     * deja, une inversion entre {@code bookings} et {@code reviews} passait la
     * compilation sans bruit.</p>
     */
    public record Increment(long views, long bookings, long guests, long reviews,
            BigDecimal rating, BigDecimal bookingValue, long checkIns,
            long ticketsIssued, long scannedEntries) {

        public Increment {
            rating = rating == null ? BigDecimal.ZERO : rating;
            bookingValue = bookingValue == null ? BigDecimal.ZERO : bookingValue;
        }

        public static Increment none() {
            return new Increment(0, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, 0);
        }

        /** Rien a projeter : ni compteur, ni montant. */
        public boolean isEmpty() {
            return views == 0 && bookings == 0 && guests == 0 && reviews == 0
                    && checkIns == 0 && ticketsIssued == 0 && scannedEntries == 0
                    && bookingValue.signum() == 0;
        }
    }

    public boolean apply(UUID eventId, Increment increment) {
        if (!appliedEventIds.add(eventId)) {
            return false;
        }
        totalViews = Math.max(0, totalViews + increment.views());
        totalBookings = Math.max(0, totalBookings + increment.bookings());
        totalGuests = Math.max(0, guests() + increment.guests());
        if (increment.reviews() > 0) {
            BigDecimal totalRating = avgRating.multiply(BigDecimal.valueOf(totalReviews));
            totalReviews += increment.reviews();
            avgRating = totalRating.add(increment.rating().multiply(BigDecimal.valueOf(increment.reviews())))
                    .divide(BigDecimal.valueOf(totalReviews), 2, java.math.RoundingMode.HALF_UP);
        }
        grossBookingValue = grossBookingValue.add(increment.bookingValue());
        if (grossBookingValue.signum() < 0) {
            grossBookingValue = BigDecimal.ZERO;
        }
        totalCheckIns = Math.max(0, totalCheckIns + increment.checkIns());
        totalTicketsIssued = Math.max(0, ticketsIssued() + increment.ticketsIssued());
        totalScannedEntries = Math.max(0, scannedEntries() + increment.scannedEntries());
        return true;
    }

    /*
     * Les trois champs ajoutes en G4 sont absents des documents ecrits avant,
     * et OpenSearch rend alors `null`, pas zero. Ces lecteurs ramenent le nul a
     * zero une fois pour toutes, au lieu de le faire a chaque addition.
     */
    private long guests() {
        return totalGuests == null ? 0L : totalGuests;
    }

    private long ticketsIssued() {
        return totalTicketsIssued == null ? 0L : totalTicketsIssued;
    }

    private long scannedEntries() {
        return totalScannedEntries == null ? 0L : totalScannedEntries;
    }
}
