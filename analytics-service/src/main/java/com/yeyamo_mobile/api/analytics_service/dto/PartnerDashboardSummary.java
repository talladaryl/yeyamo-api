package com.yeyamo_mobile.api.analytics_service.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Le tableau de bord d'un partenaire sur une periode (G4 R76).
 *
 * <p>Chaque nombre dit CE QU'IL COMPTE, et rien d'autre :</p>
 *
 * <ul>
 *   <li>{@code postViews} : les vues des publications du partenaire ;</li>
 *   <li>{@code confirmedBookings} / {@code bookedGuests} : les reservations
 *       confirmees, et le nombre de personnes qu'elles representent ;</li>
 *   <li>{@code amountDueOnSite} : le montant total A REGLER SUR PLACE. Aucun
 *       encaissement : {@code PAYMENTS_ENABLED} reste faux, donc ce montant est
 *       un du, jamais une recette ;</li>
 *   <li>{@code ticketsIssued} : les billets emis ;</li>
 *   <li>{@code scannedEntries} : les entrees controlees, reservations et
 *       billets confondus.</li>
 * </ul>
 *
 * <p>Il n'y a PAS de vues de lieux ni d'evenements : aucun evenement de domaine
 * ne les porte (aucun {@code place.viewed} ni {@code event.viewed} n'existe
 * dans les 40 modules), donc ce chiffre ne peut pas etre calcule et il est
 * retire de l'ecran plutot qu'affiche a zero.</p>
 */
public record PartnerDashboardSummary(
        UUID partnerId,
        LocalDate from,
        LocalDate to,
        int periodDays,
        String timezone,
        long postViews,
        long confirmedBookings,
        long bookedGuests,
        BigDecimal amountDueOnSite,
        String currency,
        long ticketsIssued,
        long scannedEntries) {
}
