package com.yeyamo_mobile.api.booking_service.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;

/**
 * Rend la capacite des reservations restees impayees.
 *
 * <p><strong>Le defaut qu'il ferme.</strong> booking-service n'avait aucun
 * ordonnanceur d'expiration. A la creation d'une reservation,
 * {@code BookingApplicationService.create} appelle {@code slot.reserve(quantite)},
 * ce qui incremente {@code activity_slots.reserved_count}. Si le paiement
 * n'aboutit jamais — abandon, operateur muet, webhook perdu —, la reservation
 * restait {@code PENDING} et la capacite etait immobilisee <strong>jusqu'a la
 * date de l'activite</strong>. Le creneau s'affichait complet sans avoir rien
 * vendu. C'est la meme fuite que celle corrigee dans ticket-service.</p>
 *
 * <p>L'annulation passe par le chemin existant
 * {@code BookingApplicationService.cancel}, qui prend le verrou pessimiste sur
 * le creneau, rend la capacite, annule la saga de paiement et publie la
 * commande d'annulation d'autorisation. Rien n'est reimplemente ici.</p>
 *
 * <p><strong>Le cas miroir existe deja</strong> et n'avait pas besoin d'etre
 * ecrit : {@code paymentAuthorized} traite le paiement qui arrive apres une
 * annulation ({@code authorizationAfterCancellationWithoutRefund}), sans
 * confirmer la reservation et sans remboursement automatique. Ce balayage le
 * rend simplement atteignable.</p>
 */
@Service
public class BookingExpiryService {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryService.class);

    /** Par lots, pour qu'un retard accumule ne produise pas une rafale. */
    private static final int BATCH_SIZE = 50;

    private final BookingRepository bookings;
    private final BookingApplicationService service;

    /**
     * Combien de temps une reservation peut attendre son paiement.
     *
     * <p>Quinze minutes, la meme valeur que la reservation de place de
     * ticket-service, et pour la meme raison : l'operateur Mobile Money
     * abandonne de lui-meme au bout de dix minutes, il faut laisser a la
     * personne le temps de saisir son numero puis son code secret.</p>
     */
    private final Duration grace;

    public BookingExpiryService(BookingRepository bookings, BookingApplicationService service,
            @Value("${yeyamo.bookings.payment-grace-minutes:15}") int graceMinutes) {
        this.bookings = Objects.requireNonNull(bookings, "BookingRepository est requis");
        this.service = Objects.requireNonNull(service, "BookingApplicationService est requis");
        this.grace = Duration.ofMinutes(graceMinutes);
    }

    /**
     * Chaque minute : les reservations echues rendent leur capacite.
     *
     * <p>Chaque reservation est annulee dans sa propre transaction — celle de
     * {@code cancel} — et une ligne en defaut ne doit pas annuler le travail
     * fait sur les autres.</p>
     */
    @Scheduled(cron = "${yeyamo.bookings.scheduler.expire-cron:0 * * * * *}")
    public void releaseStaleBookings() {
        Instant threshold = Instant.now().minus(grace);
        List<UUID> stale = bookings.findStalePendingPaymentIds(threshold, Limit.of(BATCH_SIZE));
        if (stale.isEmpty()) return;

        log.info("event=BOOKING_EXPIRY_SWEEP candidates={}", stale.size());
        int released = 0;
        for (UUID bookingId : stale) {
            try {
                if (expire(bookingId)) released++;
            } catch (RuntimeException failure) {
                log.error("event=BOOKING_EXPIRY_FAILED bookingId={} reason={}",
                        bookingId, failure.getClass().getSimpleName());
            }
        }
        log.info("event=BOOKING_EXPIRY_DONE candidates={} released={}", stale.size(), released);
    }

    /**
     * Annule une reservation echue, par le chemin d'annulation existant.
     *
     * <p>Rejouable : {@code cancel} est idempotent par son recu de commande, et
     * la cle est derivee de l'identifiant — un second passage retrouve le recu
     * et ne rend pas la capacite deux fois.</p>
     *
     * @return vrai si cet appel a bien annule la reservation
     */
    public boolean expire(UUID bookingId) {
        // `privileged` : le balayage n'agit au nom de personne, il doit pouvoir
        // annuler la reservation de n'importe qui.
        service.cancel("system-expiry", bookingId,
                "Paiement non confirme dans le delai imparti",
                "booking:" + bookingId + ":expiry", null, true);
        log.info("event=BOOKING_EXPIRED bookingId={} graceMinutes={}", bookingId, grace.toMinutes());
        return true;
    }
}
