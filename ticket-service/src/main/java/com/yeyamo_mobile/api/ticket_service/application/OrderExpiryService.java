package com.yeyamo_mobile.api.ticket_service.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketOrderRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketOrderEntity;

/**
 * Libere les places des commandes restees impayees.
 *
 * <p><strong>Le defaut qu'il ferme.</strong> A la creation d'une commande,
 * {@code OrderService} passe la reservation de place en {@code CONSUMED} et la
 * place reste comptee dans {@code quantity_reserved}. Or
 * {@code InventoryService.releaseExpiredHolds} ne regarde que les reservations
 * {@code ACTIVE} ({@code SpringTicketHoldRepository:19}) : une commande
 * abandonnee, ou dont le paiement n'aboutit jamais, gardait donc ses places
 * <strong>indefiniment</strong>. Les requetes {@code findExpiredOrders} et
 * {@code expireOldOrders} existaient dans {@code TicketOrderRepository} mais
 * <strong>n'avaient aucun appelant</strong>. Un evenement finissait par
 * s'afficher complet sans avoir rien vendu.</p>
 *
 * <p>La liberation reutilise {@code InventoryService.compensateFailedPayment},
 * qui prend le verrou pessimiste sur le type de billet et ne fait rien si la
 * reservation n'est plus {@code CONSUMED} — ce balayage est donc rejouable.</p>
 *
 * <p><strong>Consequence a connaitre</strong> : des que les places sont
 * rendues, un paiement qui reussit apres coup ne peut plus produire de billet.
 * C'est {@code PaymentEventConsumer} qui traite ce cas, en marquant le paiement
 * a rembourser plutot qu'en emettant un billet sans place.</p>
 */
@Service
public class OrderExpiryService {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryService.class);

    private final SpringTicketOrderRepository orders;
    private final InventoryService inventory;

    public OrderExpiryService(SpringTicketOrderRepository orders, InventoryService inventory) {
        this.orders = Objects.requireNonNull(orders, "SpringTicketOrderRepository est requis");
        this.inventory = Objects.requireNonNull(inventory, "InventoryService est requis");
    }

    /**
     * Toutes les minutes : les commandes echues rendent leurs places.
     *
     * <p>Chaque commande est traitee dans sa propre transaction : une seule
     * ligne en defaut ne doit pas annuler la liberation des autres.</p>
     */
    @Scheduled(cron = "${yeyamo.tickets.scheduler.expire-orders-cron:0 * * * * *}")
    public void releaseExpiredOrders() {
        List<TicketOrderEntity> expired = orders.findExpiredAwaitingPayment(Instant.now());
        if (expired.isEmpty()) return;

        log.info("event=TICKET_ORDER_EXPIRY_SWEEP candidates={}", expired.size());
        int released = 0;
        for (TicketOrderEntity order : expired) {
            try {
                if (expire(order.getId())) released++;
            } catch (RuntimeException failure) {
                // La commande suivante doit quand meme etre traitee.
                log.error("event=TICKET_ORDER_EXPIRY_FAILED orderId={} reason={}",
                        order.getId(), failure.getMessage());
            }
        }
        log.info("event=TICKET_ORDER_EXPIRY_DONE released={}", released);
    }

    /**
     * Une commande : places rendues, commande close.
     *
     * @return vrai si cet appel a bien expire la commande
     */
    @Transactional
    public boolean expire(java.util.UUID orderId) {
        TicketOrderEntity order = orders.findById(orderId).orElse(null);
        if (order == null) return false;
        // Rejouable : une commande deja close ne revient pas en arriere.
        if (order.getStatus() != TicketOrderStatus.CREATED
                && order.getStatus() != TicketOrderStatus.AWAITING_PAYMENT) {
            return false;
        }

        // Idempotent : ne fait rien si la reservation n'est plus CONSUMED.
        inventory.compensateFailedPayment(orderId);

        order.setStatus(TicketOrderStatus.EXPIRED);
        order.setPaymentStatus("EXPIRED");
        orders.save(order);
        log.info("event=TICKET_ORDER_EXPIRED orderId={}", orderId);
        return true;
    }
}
