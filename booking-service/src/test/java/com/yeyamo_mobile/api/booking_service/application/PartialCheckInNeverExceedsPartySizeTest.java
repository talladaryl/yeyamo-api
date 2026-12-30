package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.booking_service.domain.BookingStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingEntity;

/**
 * F3.2 - L'entree partielle ne fait JAMAIS entrer plus que l'effectif.
 *
 * <p><strong>Ce qui ne marchait pas.</strong> {@code BookingEntity.checkIn} etait
 * TOUT-OU-RIEN : le statut passait de CONFIRMED a CHECKED_IN pour la reservation
 * entiere, et un second scan rendait {@code ALREADY_CHECKED_IN}. Une famille de
 * trois dont deux arrivent en avance devait donc attendre, ou bien tout faire
 * entrer d'un coup sans que personne ne compte.</p>
 *
 * <p><strong>Ce que ce test garde.</strong> La borne, dans les deux sens : on ne
 * peut pas faire entrer plus de monde qu'il n'y en a, ni en plusieurs fois, ni
 * d'un coup, ni en redemandant apres la fin. C'est la regle qui protege le
 * partenaire -- un QR qui ferait entrer dix personnes pour trois places payees
 * serait un trou dans sa caisse.</p>
 *
 * <p>Au niveau de l'ENTITE, sans Spring : la regle vit la, et un test de service
 * la verifierait a travers deux couches qui ne la decident pas.</p>
 */
class PartialCheckInNeverExceedsPartySizeTest {

    private static final String STAFF = "auth-5";

    private static BookingEntity confirmedFor(int partySize) {
        Instant start = Instant.now().plus(1, ChronoUnit.HOURS);
        ActivitySlotEntity slot = ActivitySlotEntity.create(
                "activity-1", STAFF, start, start.plus(2, ChronoUnit.HOURS), 20,
                new BigDecimal("2500.00"), "XAF");
        BookingEntity booking = BookingEntity.pending("YY-TEST-1", "auth-4", slot, partySize);
        booking.confirm();
        return booking;
    }

    /** Le point du test : en plusieurs fois, jamais au-dela du total. */
    @Test
    @DisplayName("Trois personnes entrent en deux fois, et pas une de plus")
    void threePeopleEnterInTwoStepsAndNoMore() {
        BookingEntity booking = confirmedFor(3);

        assertEquals(2, booking.checkIn(2, STAFF), "deux personnes entrent");
        assertEquals(2, booking.getCheckedInCount());
        assertEquals(1, booking.remainingToCheckIn());
        // Tant qu'il reste du monde, la reservation reste CONFIRMED : c'est ce qui
        // permet au scan suivant de la retrouver.
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        assertNull(booking.getCheckedInAt(), "la date d'entree ne se pose qu'a la fin");

        assertEquals(1, booking.checkIn(1, STAFF), "la derniere entre");
        assertEquals(3, booking.getCheckedInCount());
        assertEquals(0, booking.remainingToCheckIn());
        assertEquals(BookingStatus.CHECKED_IN, booking.getStatus());
        assertFalse(booking.getCheckedInAt() == null, "la date d'entree complete est posee");
    }

    /** Demander plus que le reste n'en fait entrer que le reste. */
    @Test
    @DisplayName("Demander plus que le reste n'en fait entrer que le reste")
    void askingForMoreThanRemainingEntersOnlyTheRemaining() {
        BookingEntity booking = confirmedFor(3);
        booking.checkIn(2, STAFF);

        assertEquals(1, booking.checkIn(99, STAFF), "une seule place restait");
        assertEquals(3, booking.getCheckedInCount(), "jamais plus que l'effectif");
    }

    /** D'un seul coup, le depassement est tout aussi impossible. */
    @Test
    @DisplayName("Demander dix pour trois places en fait entrer trois")
    void askingForTenOnThreeSeatsEntersThree() {
        BookingEntity booking = confirmedFor(3);

        assertEquals(3, booking.checkIn(10, STAFF));
        assertEquals(3, booking.getCheckedInCount());
        assertEquals(BookingStatus.CHECKED_IN, booking.getStatus());
    }

    /**
     * Apres la fin, plus rien n'entre.
     *
     * <p>La reservation est alors CHECKED_IN, donc {@code checkIn} leve -- c'est le
     * contrat d'avant, conserve : le service le traduit en
     * {@code ALREADY_CHECKED_IN} sans exception visible du scanner.</p>
     */
    @Test
    @DisplayName("Une réservation entièrement entrée refuse toute entrée de plus")
    void afullyCheckedInBookingRefusesMore() {
        BookingEntity booking = confirmedFor(2);
        booking.checkIn(2, STAFF);

        assertEquals(BookingStatus.CHECKED_IN, booking.getStatus());
        // `invalid()` leve une BookingException, pas une IllegalStateException :
        // c'est le type que le service traduit en resultat nomme pour le scanner.
        org.junit.jupiter.api.Assertions.assertThrows(
                com.yeyamo_mobile.api.booking_service.domain.BookingException.class,
                () -> booking.checkIn(1, STAFF));
        assertEquals(2, booking.getCheckedInCount(), "le compteur n'a pas bouge");
    }

    /** Un nombre absurde ne fait pas entrer zero ni un negatif. */
    @Test
    @DisplayName("Zéro ou un nombre négatif font entrer une personne, pas moins")
    void zeroOrNegativeEntersOnePerson() {
        BookingEntity booking = confirmedFor(3);

        assertEquals(1, booking.checkIn(0, STAFF));
        assertEquals(1, booking.checkIn(-5, STAFF));
        assertEquals(2, booking.getCheckedInCount());
    }

    /** La forme sans nombre fait entrer tout le reste : le comportement d'avant. */
    @Test
    @DisplayName("Sans nombre, tout l'effectif entre — le comportement d'avant")
    void withoutAcountEverybodyEnters() {
        BookingEntity booking = confirmedFor(4);

        booking.checkIn(STAFF);

        assertEquals(4, booking.getCheckedInCount());
        assertEquals(BookingStatus.CHECKED_IN, booking.getStatus());
    }

    /**
     * La BASE porte la meme regle, et c'est elle qui tranche en concurrence.
     *
     * <p>Deux scans simultanes peuvent passer le controle applicatif ensemble --
     * chacun lit « il reste 1 » avant que l'autre n'ecrive. La contrainte de la
     * base est la seule barriere qui tienne dans ce cas, et un test de comportement
     * ne peut pas la voir.</p>
     */
    @Test
    @DisplayName("La contrainte est aussi portée par la base")
    void thedatabaseCarriesTheRuleToo() throws IOException {
        Path migration = Path.of("src", "main", "resources", "db", "migration",
                "V12__partial_check_in.sql");
        String sql = Files.readString(migration, StandardCharsets.UTF_8);

        assertTrue(sql.contains("ck_bookings_checked_in_count"), "la contrainte a disparu");
        assertTrue(sql.contains("checked_in_count <= quantity"), "la borne haute a disparu");
        assertTrue(sql.contains("checked_in_count >= 0"), "la borne basse a disparu");
        // Les reservations deja entrees doivent valoir leur effectif, sinon elles
        // autoriseraient N entrees de plus.
        assertTrue(sql.contains("SET checked_in_count = quantity"),
                "l'initialisation des reservations deja entrees a disparu");
        // Et cette initialisation doit rester rejouable.
        assertTrue(sql.contains("AND checked_in_count = 0"),
                "l'initialisation n'est plus rejouable sans defaire un comptage");
    }
}
