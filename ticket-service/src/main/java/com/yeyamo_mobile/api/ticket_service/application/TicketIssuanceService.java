package com.yeyamo_mobile.api.ticket_service.application;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.crypto.QrTokenService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class TicketIssuanceService {
    
    private static final Logger logger = LoggerFactory.getLogger(TicketIssuanceService.class);
    
    private final SpringTicketRepository ticketRepository;
    private final SpringTicketOrderRepository orderRepository;
    private final SpringTicketHoldRepository holdRepository;
    private final QrTokenService qrTokenService;
    private final OutboxService outboxService;
    
    public TicketIssuanceService(
            SpringTicketRepository ticketRepository,
            SpringTicketOrderRepository orderRepository,
            SpringTicketHoldRepository holdRepository,
            QrTokenService qrTokenService,
            OutboxService outboxService) {
        this.ticketRepository = ticketRepository;
        this.orderRepository = orderRepository;
        this.holdRepository = holdRepository;
        this.qrTokenService = qrTokenService;
        this.outboxService = outboxService;
    }
    
    /**
     * Issue tickets after payment confirmed
     * Idempotent operation
     */
    @Transactional
    public List<TicketEntity> issueTickets(UUID orderId) {
        logger.info("Issuing tickets for order: {}", orderId);
        
        // 1. Load order
        TicketOrderEntity order = orderRepository.findById(orderId)
            .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        
        // 2. Check if tickets already issued (idempotency)
        List<TicketEntity> existingTickets = ticketRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        if (!existingTickets.isEmpty()) {
            logger.info("Tickets already issued for order: {}", orderId);
            return existingTickets;
        }
        
        // 3. Validate order status
        if (order.getPaymentStatus() == null || !order.getPaymentStatus().equals("CONFIRMED")) {
            throw new IllegalStateException("Order payment not confirmed: " + order.getPaymentStatus());
        }
        
        if (order.getStatus() == TicketOrderStatus.ISSUED) {
            logger.warn("Order already marked as issued: {}", orderId);
            return existingTickets;
        }
        
        // 4. Get hold to know quantity
        TicketHoldEntity hold = holdRepository.findByOrderId(orderId)
            .orElseThrow(() -> new IllegalStateException("Hold not found for order: " + orderId));
        
        // 5. Issue tickets
        List<TicketEntity> tickets = new ArrayList<>();
        
        for (int i = 0; i < hold.getQuantity(); i++) {
            TicketEntity ticket = new TicketEntity();
            ticket.setOrderId(orderId);
            ticket.setEventId(order.getEventId());
            ticket.setTicketTypeId(hold.getTicketTypeId());
            ticket.setOwnerUserId(order.getUserId());
            ticket.setSerialNumber(generateSerialNumber(order, i));
            ticket.setStatus(TicketStatus.VALID);
            ticket.setIssuedAt(Instant.now());
            
            ticket = ticketRepository.save(ticket);
            
            /*
             * C.1. UN BILLET N'EST JAMAIS EMIS SANS SON QR.
             *
             * <p><strong>Ce que faisait ce bloc.</strong> Il rattrapait
             * {@code Exception}, journalisait, et continuait -- « QR can be
             * regenerated later if needed ». Le billet etait donc enregistre
             * VALID, la commande passait a ISSUED, la place etait consommee et
             * l'evenement « billets emis » partait, pour un billet sans aucune
             * accreditation en base. C'est exactement ce qui se produit quand la
             * cle de signature manque (F3.3) : la generation leve
             * « No active signing key available », et l'acheteur repartait avec un
             * billet impossible a presenter a l'entree.</p>
             *
             * <p>L'echec remonte desormais. Les deux appelants sont
             * transactionnels : la commande gratuite annule tout -- commande,
             * reservation de place, consommation -- et le paiement confirme
             * annule sa transaction, donc Kafka redelivre et l'emission est
             * reessayee. Dans les deux cas, rien n'est enregistre a moitie.</p>
             *
             * <p>Le journal ne porte que des identifiants techniques : ni porteur,
             * ni jeton, ni cle.</p>
             */
            try {
                qrTokenService.generateQrToken(ticket);
            } catch (RuntimeException failure) {
                logger.error("event=TICKET_QR_GENERATION_FAILED orderId={} ticketId={} reason={}",
                        orderId, ticket.getId(), failure.getClass().getSimpleName());
                throw new QrGenerationFailedException(orderId, failure);
            }
            
            tickets.add(ticket);
        }
        
        // 6. Update order status
        order.setStatus(TicketOrderStatus.ISSUED);
        order.setIssuedAt(Instant.now());
        orderRepository.save(order);
        
        // 7. Publish tickets issued event (via outbox)
        outboxService.publishTicketsIssued(
            orderId.toString(),
            order.getPartnerId(),
            order.getEventId(),
            tickets.stream().map(TicketEntity::getId).map(UUID::toString).toList(),
            order.getTotalAmount(),
            order.getCurrency(),
            /*
             * F6.1. Le DESTINATAIRE et le TITRE.
             *
             * <p>Sans eux, notification-service n'avait personne a qui adresser
             * la confirmation, et aucun moyen de nommer l'evenement : obtenir un
             * billet ne produisait aucune notification.</p>
             */
            order.getUserId(),
            eventTitleOf(order.getEventId())
        );
        
        logger.info("Issued {} tickets for order: {}", tickets.size(), orderId);
        
        return tickets;
    }
    
    /**
     * Get ticket with QR code
     */
    @Transactional
    public TicketWithQr getTicketWithQr(UUID ticketId, String userId) {
        TicketEntity ticket = ticketRepository.findById(ticketId)
            .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));
        
        // Verify ownership
        if (!ticket.getOwnerUserId().equals(userId)) {
            throw new SecurityException("Ticket does not belong to user");
        }
        
        // Generate fresh QR token if needed
        String qrToken = qrTokenService.generateQrToken(ticket);
        
        return new TicketWithQr(ticket, qrToken);
    }
    
    /**
     * Get user tickets
     */
    @Transactional(readOnly = true)
    public List<TicketEntity> getUserTickets(String userId) {
        return ticketRepository.findByOwnerUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public List<TicketEntity> getUserTickets(String userId, TicketStatus status) {
        return status == null ? getUserTickets(userId)
            : ticketRepository.findByOwnerUserIdAndStatus(userId, status);
    }

    @Transactional(readOnly = true)
    public TicketEntity getUserTicket(UUID ticketId, String userId) {
        TicketEntity ticket = ticketRepository.findById(ticketId)
            .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));
        if (!ticket.getOwnerUserId().equals(userId)) throw new SecurityException("Ticket does not belong to user");
        return ticket;
    }
    
    /**
     * Le titre de l'evenement, pour la notification de confirmation (F6.1).
     *
     * <p>Le client est pose par un SETTEUR facultatif, et non par le
     * constructeur : une dizaine de tests construisent ce service a cinq
     * arguments, et leur imposer une dependance dont ils n'ont pas besoin serait
     * du bruit. Absent ou muet, le titre vaut `null` et la notification part
     * quand meme -- une confirmation sans titre vaut mieux qu'aucune.</p>
     */
    private EventDetailsClient eventDetails;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEventDetails(EventDetailsClient value) {
        this.eventDetails = value;
    }

    private String eventTitleOf(String eventId) {
        if (eventDetails == null || eventId == null) {
            return null;
        }
        try {
            return eventDetails.find(eventId).map(EventDetailsClient.EventDetails::title).orElse(null);
        } catch (RuntimeException unavailable) {
            // Une notification ne doit JAMAIS faire echouer l'emission d'un billet.
            logger.warn("event=TICKET_EVENT_TITLE_UNAVAILABLE eventId={} reason={}",
                    eventId, unavailable.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * La place de ce billet dans sa commande, et la taille de la commande (F3.2).
     *
     * <p><strong>Pourquoi c'est necessaire.</strong> Une commande de trois places
     * emet DEJA trois billets, chacun avec son numero de serie et son QR -- la
     * boucle d'emission le fait depuis l'origine. Mais rien ne le DISAIT : les
     * trois billets etaient identiques a l'ecran, et la personne ne savait ni
     * lequel presenter ni combien elle en avait. « Billet 2 sur 3 » repond aux
     * deux.</p>
     *
     * <p>Le rang vient de l'ordre d'emission, stable parce que les billets sont
     * lus par {@code createdAt} croissant ; le numero de serie departage deux
     * billets emis dans la meme milliseconde. Rien n'est stocke : un rang en
     * colonne devrait etre maintenu a chaque annulation partielle, alors qu'il se
     * deduit sans ambiguite.</p>
     *
     * @return le rang, de 1 a la taille de la commande, et la taille ; les deux
     *     nuls quand la commande n'a qu'un billet -- l'ecran n'affiche alors rien
     */
    @Transactional(readOnly = true)
    public int[] seatOf(TicketEntity ticket) {
        if (ticket.getOrderId() == null) {
            return new int[] { 0, 0 };
        }
        List<TicketEntity> siblings = new java.util.ArrayList<>(
                ticketRepository.findByOrderIdOrderByCreatedAtAsc(ticket.getOrderId()));
        siblings.sort(java.util.Comparator
                .comparing(TicketEntity::getCreatedAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                .thenComparing(TicketEntity::getSerialNumber, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        if (siblings.size() <= 1) {
            return new int[] { 0, 0 };
        }
        for (int index = 0; index < siblings.size(); index++) {
            if (siblings.get(index).getId().equals(ticket.getId())) {
                return new int[] { index + 1, siblings.size() };
            }
        }
        return new int[] { 0, siblings.size() };
    }

    /**
     * Get valid tickets for user
     */
    @Transactional(readOnly = true)
    public List<TicketEntity> getValidUserTickets(String userId) {
        return ticketRepository.findByOwnerUserIdAndStatus(userId, TicketStatus.VALID);
    }
    
    /**
     * Cancel ticket (refund scenario)
     */
    @Transactional
    public void cancelTicket(UUID ticketId, String reason) {
        TicketEntity ticket = ticketRepository.findById(ticketId)
            .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));
        
        if (ticket.isUsed()) {
            throw new IllegalStateException("Cannot cancel used ticket");
        }
        
        ticket.cancel();
        ticketRepository.save(ticket);
        
        // Revoke QR token
        qrTokenService.revokeQrToken(ticketId);
        
        logger.info("Cancelled ticket: {} - Reason: {}", ticketId, reason);
    }
    
    /**
     * Refund ticket
     */
    @Transactional
    public void refundTicket(UUID ticketId) {
        TicketEntity ticket = ticketRepository.findById(ticketId)
            .orElseThrow(() -> new IllegalArgumentException("Ticket not found: " + ticketId));
        
        ticket.refund();
        ticketRepository.save(ticket);
        
        // Revoke QR token
        qrTokenService.revokeQrToken(ticketId);
        
        logger.info("Refunded ticket: {}", ticketId);
    }
    
    private String generateSerialNumber(TicketOrderEntity order, int index) {
        return String.format("%s-%03d", order.getReference(), index + 1);
    }
    
    // DTOs
    public record TicketWithQr(
        TicketEntity ticket,
        String qrToken
    ) {}

    /**
     * La generation du QR a echoue : AUCUN billet n'est emis (C.1).
     *
     * <p>Traduite en 503 {@code TICKET_QR_UNAVAILABLE} par
     * {@code TicketBusinessExceptionHandler} : c'est une indisponibilite, pas une
     * faute de l'acheteur, et elle se reessaie.</p>
     */
    public static class QrGenerationFailedException extends RuntimeException {
        public QrGenerationFailedException(UUID orderId, Throwable cause) {
            super("Le billet n'a pas pu etre emis : son QR n'a pas pu etre signe (commande "
                    + orderId + "). Aucun billet n'a ete enregistre.", cause);
        }
    }
}
