package com.yeyamo_mobile.api.booking_service.application;
import java.math.BigDecimal;import java.time.Instant;import java.util.List;import java.util.UUID;import com.yeyamo_mobile.api.booking_service.domain.*;
public final class AdminBookingDtos{private AdminBookingDtos(){}/**
  * Une ligne de la liste des reservations, cote console.
  *
  * <p>P5 ajoute les trois derniers champs : {@code refundAmount} et
  * {@code refundReason} disent ce qu'il reste a rembourser <strong>a la main</strong>
  * et pourquoi ({@code CUSTOMER_CANCELLATION_IN_TIME}), et {@code amountRetained} ce
  * qui reste acquis au partenaire apres une annulation tardive ou une absence.
  * Sans eux, l'administrateur voyait l'etat du paiement sans savoir quel montant
  * verser.</p>
  */
 public record AdminBookingSummary(UUID id,String reference,String userId,String userDisplayName,String partnerId,String partnerName,String resourceType,String resourceId,String resourceName,BigDecimal amount,String currency,PaymentStatus paymentStatus,BookingStatus bookingStatus,Instant bookingDate,Instant createdAt,BigDecimal refundAmount,String refundReason,BigDecimal amountRetained){}public record AdminBookingDetail(AdminBookingSummary booking,List<BookingDtos.HistoryView>statusHistory,SubjectSummary user,SubjectSummary partner,ResourceSummary resource,PaymentSummary payment,List<String>supportNotes,Instant confirmedAt,Instant cancelledAt,Instant completedAt){}public record SubjectSummary(String id,String name){}public record ResourceSummary(String type,String id,String name,UUID slotId,Instant startsAt,Instant endsAt){}public record PaymentSummary(PaymentStatus status,BigDecimal amount,String currency){}public record AdminBookingStats(long total,long pending,long confirmed,long cancelled,long completed,BigDecimal grossAmount){}}
