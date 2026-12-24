package com.yeyamo_mobile.api.ticket_service.application;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class InventoryService {
    
    private static final Logger logger = LoggerFactory.getLogger(InventoryService.class);
    
    private final SpringTicketHoldRepository holdRepository;
    private final SpringTicketTypeRepository ticketTypeRepository;
    private final SpringTicketSaleConfigurationRepository configurationRepository;
    private final SpringTicketRepository ticketRepository;
    private final int holdTtlMinutes;
    
    public InventoryService(
            SpringTicketHoldRepository holdRepository,
            SpringTicketTypeRepository ticketTypeRepository,
            SpringTicketSaleConfigurationRepository configurationRepository,
            SpringTicketRepository ticketRepository,
            // 15 minutes, et non 10 (X7 §3.6). L'operateur Mobile Money fait
            // echouer l'operation de lui-meme au bout de 10 minutes : une
            // reservation de place de 10 minutes expirait donc **en meme temps**
            // que le paiement, sans laisser a la personne le temps de saisir son
            // numero puis son code secret. `OrderService` fait heriter la
            // commande de cette echeance, et le compte a rebours du mobile la
            // lit depuis le serveur : cette valeur gouverne toute la chaine.
            @Value("${yeyamo.tickets.hold-ttl-minutes:15}") int holdTtlMinutes) {
        this.holdRepository = holdRepository;
        this.ticketTypeRepository = ticketTypeRepository;
        this.configurationRepository = configurationRepository;
        this.ticketRepository = ticketRepository;
        this.holdTtlMinutes = holdTtlMinutes;
    }
    
    /**
     * Create a hold (reservation) for tickets
     * Idempotent operation
     */
    @Transactional
    public TicketHoldEntity createHold(CreateHoldRequest request) {
        // 1. Idempotency check
        Optional<TicketHoldEntity> existing = holdRepository
            .findByUserIdAndIdempotencyKey(request.userId(), request.idempotencyKey());
        
        if (existing.isPresent()) {
            logger.info("Hold already exists for idempotency key: {}", request.idempotencyKey());
            return existing.get();
        }
        
        // 2. Load ticket type with pessimistic lock
        TicketTypeEntity ticketType = ticketTypeRepository
            .findByIdForUpdate(request.ticketTypeId())
            .orElseThrow(() -> new IllegalArgumentException("Ticket type not found: " + request.ticketTypeId()));

        TicketSaleConfigurationEntity configuration = configurationRepository
            .findById(ticketType.getSaleConfigurationId())
            .orElseThrow(() -> new IllegalStateException("Sale configuration not found"));
        Instant now = Instant.now();
        validateSaleWindow(request, ticketType, configuration, now);

        requireOpenEvent(request.eventId());

        long buyerQuantity = holdRepository.sumReservedByUserAndEvent(
            request.userId(), request.eventId(), now
        ) + ticketRepository.countOwnedTicketsForEvent(request.userId(), request.eventId());
        if (buyerQuantity + request.quantity() > configuration.getMaxTicketsPerBuyer()) {
            // T2-C 3 : un refus TYPE, rendu 409 avec le maximum documente. Avant,
            // c'etait un IllegalArgumentException -- 400 sans code exploitable, et
            // l'application ne pouvait ni le nommer ni dire la limite.
            throw new MaxTicketsPerBuyerException(configuration.getMaxTicketsPerBuyer(), (int) buyerQuantity);
        }
        
        // 3. Validate availability
        if (!ticketType.canReserve(request.quantity())) {
            int available = ticketType.getAvailableQuantity();
            throw new InsufficientInventoryException(
                String.format("Cannot reserve %d tickets. Only %d available", 
                    request.quantity(), available)
            );
        }
        
        // 4. Reserve inventory (optimistic locking)
        ticketType.reserve(request.quantity());
        ticketTypeRepository.save(ticketType);
        
        // 5. Create hold
        TicketHoldEntity hold = new TicketHoldEntity();
        hold.setUserId(request.userId());
        hold.setEventId(request.eventId());
        hold.setTicketTypeId(ticketType.getId());
        hold.setQuantity(request.quantity());
        hold.setExpiresAt(Instant.now().plusSeconds(holdTtlMinutes * 60L));
        hold.setStatus("ACTIVE");
        hold.setIdempotencyKey(request.idempotencyKey());
        
        hold = holdRepository.save(hold);
        
        logger.info("Created hold: {} for user: {} ({} tickets)", 
            hold.getId(), request.userId(), request.quantity());
        
        return hold;
    }

    /**
     * Une activite TERMINEE ne delivre plus de billet (T2-C 3, etape 5).
     *
     * <p><strong>Le defaut corrige.</strong> Rien, dans toute la chaine de
     * reservation, ne regardait la date de fin de l'evenement. La fenetre de
     * vente de {@link #validateSaleWindow} est une autre regle : elle porte sur
     * le type de billet et peut tres bien rester ouverte apres l'evenement --
     * c'est le cas en production, ou la fenetre a ete deduite de la date de
     * debut. Un billet restait donc obtenable pour un evenement passe.</p>
     *
     * <p><strong>Volontairement ferme en cas de panne.</strong> Si event-service
     * ne repond pas, on ne peut PAS affirmer que l'evenement est encore ouvert :
     * {@code EventDetailsClient.require} leve alors
     * {@code DependencyUnavailableException}, rendue 503. Emettre un billet pour
     * un evenement peut-etre termine serait pire que de faire attendre.</p>
     *
     * <p>Le client est injecte par mutateur et {@code required = false} : absent,
     * la verification est inactive, comme pour les autres dependances optionnelles
     * de ce service. Elle n'est jamais CONTOURNEE -- un client present qui ne
     * repond pas refuse.</p>
     */
    private void requireOpenEvent(String eventId) {
        if (eventDetails == null) return;
        Instant endsAt = eventDetails.require(eventId).endAt();
        if (endsAt != null && endsAt.isBefore(Instant.now())) {
            throw new EventClosedException(endsAt);
        }
    }

    private EventDetailsClient eventDetails;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEventDetails(EventDetailsClient value) { this.eventDetails = value; }

    private void validateSaleWindow(
            CreateHoldRequest request,
            TicketTypeEntity ticketType,
            TicketSaleConfigurationEntity configuration,
            Instant now) {
        if (!configuration.getEventId().equals(request.eventId())) {
            throw new IllegalArgumentException("Ticket type does not belong to event");
        }
        if (!"ACTIVE".equals(configuration.getStatus()) || !"ACTIVE".equals(ticketType.getStatus())) {
            throw new IllegalStateException("Ticket sales are not active");
        }
        Instant startsAt = ticketType.getSalesStartAt() != null
            ? ticketType.getSalesStartAt() : configuration.getSalesStartAt();
        Instant endsAt = ticketType.getSalesEndAt() != null
            ? ticketType.getSalesEndAt() : configuration.getSalesEndAt();
        if (now.isBefore(startsAt) || !now.isBefore(endsAt)) {
            throw new IllegalStateException("Ticket sales are outside the allowed period");
        }
    }
    
    /**
     * Release expired holds automatically
     * Scheduled job runs every 5 minutes
     */
    @Scheduled(cron = "${yeyamo.tickets.scheduler.release-holds-cron:0 */5 * * * *}")
    @Transactional
    public void releaseExpiredHolds() {
        List<TicketHoldEntity> expiredHolds = holdRepository.findExpiredHolds(Instant.now());
        
        if (expiredHolds.isEmpty()) {
            return;
        }
        
        logger.info("Found {} expired holds to release", expiredHolds.size());
        
        for (TicketHoldEntity hold : expiredHolds) {
            try {
                // Load ticket type with pessimistic lock
                TicketTypeEntity ticketType = ticketTypeRepository
                    .findByIdForUpdate(hold.getTicketTypeId())
                    .orElseThrow();
                
                // Release reservation
                ticketType.releaseReservation(hold.getQuantity());
                ticketTypeRepository.save(ticketType);
                
                // Mark hold as expired
                hold.setStatus("EXPIRED");
                holdRepository.save(hold);
                
                logger.info("Released expired hold: {} ({} tickets)", 
                    hold.getId(), hold.getQuantity());
                
            } catch (Exception e) {
                logger.error("Failed to release hold: " + hold.getId(), e);
            }
        }
        
        logger.info("Released {} expired holds", expiredHolds.size());
    }
    
    /**
     * Release a hold manually (e.g., user cancels cart)
     */
    @Transactional
    public void releaseHold(UUID holdId) {
        TicketHoldEntity hold = holdRepository.findById(holdId)
            .orElseThrow(() -> new IllegalArgumentException("Hold not found: " + holdId));
        
        if (!"ACTIVE".equals(hold.getStatus())) {
            logger.warn("Hold is not active: {}", holdId);
            return;
        }
        
        // Load ticket type with pessimistic lock
        TicketTypeEntity ticketType = ticketTypeRepository
            .findByIdForUpdate(hold.getTicketTypeId())
            .orElseThrow();
        
        // Release reservation
        ticketType.releaseReservation(hold.getQuantity());
        ticketTypeRepository.save(ticketType);
        
        // Mark hold as released
        hold.setStatus("RELEASED");
        holdRepository.save(hold);
        
        logger.info("Manually released hold: {} ({} tickets)", holdId, hold.getQuantity());
    }
    
    /**
     * Confirm sale (convert reservation to sold)
     * Called after payment confirmed
     */
    @Transactional
    public void confirmSale(UUID ticketTypeId, int quantity) {
        TicketTypeEntity ticketType = ticketTypeRepository
            .findByIdForUpdate(ticketTypeId)
            .orElseThrow();
        
        ticketType.confirmSale(quantity);
        ticketTypeRepository.save(ticketType);
        
        logger.info("Confirmed sale: {} tickets for type: {}", quantity, ticketTypeId);
    }
    
    /**
     * Compensate failed payment (release reservation)
     */
    @Transactional
    public void compensateFailedPayment(UUID holdId) {
        TicketHoldEntity hold = holdRepository.findByOrderId(holdId)
            .orElseThrow(() -> new IllegalArgumentException("Hold not found for order: " + holdId));
        
        if (!"CONSUMED".equals(hold.getStatus())) {
            return; // Already released or expired
        }
        
        TicketTypeEntity ticketType = ticketTypeRepository
            .findByIdForUpdate(hold.getTicketTypeId())
            .orElseThrow();
        
        ticketType.releaseReservation(hold.getQuantity());
        ticketTypeRepository.save(ticketType);
        
        hold.setStatus("FAILED");
        holdRepository.save(hold);
        
        logger.warn("Compensated failed payment, released hold: {}", hold.getId());
    }
    
    // DTOs
    public record CreateHoldRequest(
        String userId,
        String eventId,
        UUID ticketTypeId,
        int quantity,
        String idempotencyKey
    ) {
        public CreateHoldRequest {
            if (quantity <= 0) {
                throw new IllegalArgumentException("Quantity must be positive");
            }
        }
    }
    
    // Exceptions
    public static class InsufficientInventoryException extends RuntimeException {
        public InsufficientInventoryException(String message) {
            super(message);
        }
    }

    /** Le maximum de billets par personne, atteint. Rendu 409 avec sa valeur. */
    public static class MaxTicketsPerBuyerException extends RuntimeException {
        private final int maximum;
        private final int alreadyHeld;

        public MaxTicketsPerBuyerException(int maximum, int alreadyHeld) {
            super("Maximum tickets per buyer exceeded");
            this.maximum = maximum;
            this.alreadyHeld = alreadyHeld;
        }

        public int getMaximum() { return maximum; }
        public int getAlreadyHeld() { return alreadyHeld; }
    }

    /** L'activite est terminee : plus aucun billet n'est delivre. Rendu 409. */
    public static class EventClosedException extends RuntimeException {
        private final Instant closedAt;

        public EventClosedException(Instant closedAt) {
            super("Event is closed");
            this.closedAt = closedAt;
        }

        public Instant getClosedAt() { return closedAt; }
    }
}
