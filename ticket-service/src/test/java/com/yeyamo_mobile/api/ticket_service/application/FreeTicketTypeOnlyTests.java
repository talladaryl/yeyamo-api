package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;

/**
 * CP 4.1 — en V1, un type de billet se cree GRATUIT, et seulement gratuit.
 *
 * <p>Constat de Daryl : creer un evenement puis ajouter un type de billet
 * repondait « Service momentanement indisponible ». Ce message-la vient du repli
 * du disjoncteur de la passerelle (503 {@code SERVICE_UNAVAILABLE}) : la requete
 * n'atteignait pas ce service. Mais une fois qu'elle l'atteint, la regle produit
 * de la V1 doit etre tenue ICI.</p>
 *
 * <p>Le refus porte sur le PRIX et non sur la route : {@code @RequiresPayments} sur
 * la creation d'un type fermerait la billetterie gratuite avec la payante -- le
 * contraire de la decision produit.</p>
 */
class FreeTicketTypeOnlyTests {

    private static final UUID CONFIG = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String PARTNER = "partner-1";

    private final SpringTicketSaleConfigurationRepository configs =
            mock(SpringTicketSaleConfigurationRepository.class);
    private final SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);
    private final SpringEventStaffAssignmentRepository staff =
            mock(SpringEventStaffAssignmentRepository.class);
    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);

    /** Le service tel que Spring le construit en V1 : paiements fermes. */
    private TicketManagementService v1() {
        return new TicketManagementService(configs, types, staff, null, tickets, false);
    }

    /** Le meme, le jour ou les paiements s'ouvrent. */
    private TicketManagementService withPayments() {
        return new TicketManagementService(configs, types, staff, null, tickets, true);
    }

    private TicketManagementService.TypeConfig typeAt(BigDecimal price) {
        return new TicketManagementService.TypeConfig("STANDARD", "Entrée", null, price, 50,
                Instant.now(), Instant.now().plus(7, ChronoUnit.DAYS), null, null);
    }

    private void aConfigurationExists() {
        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setId(CONFIG);
        configuration.setEventId("event-1");
        configuration.setPartnerId(PARTNER);
        configuration.setSalesStartAt(Instant.now());
        configuration.setSalesEndAt(Instant.now().plus(7, ChronoUnit.DAYS));
        when(configs.findById(CONFIG)).thenReturn(Optional.of(configuration));
        when(types.save(any(TicketTypeEntity.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("Un type de billet GRATUIT se cree normalement")
    void aFreeTicketTypeIsCreated() {
        aConfigurationExists();

        TicketTypeEntity created = v1().type(CONFIG, PARTNER, typeAt(BigDecimal.ZERO));

        assertNotNull(created);
        assertEquals(0, created.getPrice().signum(), "le billet est bien gratuit");
        assertEquals("ACTIVE", created.getStatus(), "il est publiable tout de suite");
        assertEquals(50, created.getQuantityTotal());
        verify(types).save(any(TicketTypeEntity.class));
    }

    @Test
    @DisplayName("Un type de billet PAYANT est refuse, avec son propre motif")
    void aPaidTicketTypeIsRefused() {
        aConfigurationExists();

        TicketManagementService.PaidTicketTypesUnavailableException refused = assertThrows(
                TicketManagementService.PaidTicketTypesUnavailableException.class,
                () -> v1().type(CONFIG, PARTNER, typeAt(BigDecimal.valueOf(2500))));

        assertTrue(refused.getMessage().contains("gratuit"), refused.getMessage());
        // Refuse AVANT toute ecriture : rien n'est cree, rien n'est publie.
        verify(types, never()).save(any(TicketTypeEntity.class));
    }

    @Test
    @DisplayName("Le refus vaut aussi a la modification d'un type")
    void anUpdateToAPaidPriceIsRefusedToo() {
        TicketTypeEntity existing = new TicketTypeEntity();
        existing.setId(UUID.randomUUID());
        existing.setSaleConfigurationId(CONFIG);
        existing.setPrice(BigDecimal.ZERO);
        existing.setQuantityTotal(50);
        existing.setQuantitySold(0);
        existing.setStatus("ACTIVE");
        aConfigurationExists();
        when(types.findById(existing.getId())).thenReturn(Optional.of(existing));

        assertThrows(TicketManagementService.PaidTicketTypesUnavailableException.class,
                () -> v1().updateType(existing.getId(), PARTNER, typeAt(BigDecimal.valueOf(2500))));
    }

    @Test
    @DisplayName("Le jour ou les paiements s'ouvrent, un type payant passe sans changer le code")
    void aPaidTypeIsAcceptedOncePaymentsOpen() {
        aConfigurationExists();

        TicketTypeEntity created = withPayments().type(CONFIG, PARTNER, typeAt(BigDecimal.valueOf(2500)));

        assertEquals(0, created.getPrice().compareTo(BigDecimal.valueOf(2500)));
    }

    @Test
    @DisplayName("Un prix negatif reste une requete invalide, pas un refus de produit")
    void aNegativePriceIsStillInvalid() {
        aConfigurationExists();

        assertThrows(IllegalArgumentException.class,
                () -> v1().type(CONFIG, PARTNER, typeAt(BigDecimal.valueOf(-1))));
    }

    @Test
    @DisplayName("La creation d'un type n'est PAS fermee par @RequiresPayments")
    void theCreationRouteIsNotGuardedByThePaymentsFlag() throws Exception {
        Class<?> controller = Class.forName(
                "com.yeyamo_mobile.api.ticket_service.interfaces.rest.PartnerTicketController");
        Class<? extends java.lang.annotation.Annotation> requiresPayments =
                Class.forName("com.yeyamo.security.hardening.payments.RequiresPayments")
                        .asSubclass(java.lang.annotation.Annotation.class);

        assertFalse(controller.isAnnotationPresent(requiresPayments),
                "la classe entiere fermerait aussi la billetterie gratuite");
        for (java.lang.reflect.Method method : controller.getDeclaredMethods()) {
            assertFalse(method.isAnnotationPresent(requiresPayments),
                    "aucune route de gestion ne porte le garde : " + method.getName());
        }

        // Et il reste bien la ou de l'argent est encaisse.
        Class<?> buyer = Class.forName(
                "com.yeyamo_mobile.api.ticket_service.presentation.controller.UserTicketController");
        boolean guarded = false;
        for (java.lang.reflect.Method method : buyer.getDeclaredMethods()) {
            if (method.isAnnotationPresent(requiresPayments)) guarded = true;
        }
        assertTrue(guarded, "l'achat d'un billet payant garde son garde");
    }
}
