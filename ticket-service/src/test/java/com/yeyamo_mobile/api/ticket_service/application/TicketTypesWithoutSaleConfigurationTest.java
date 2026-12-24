package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.interfaces.rest.TicketBusinessExceptionHandler;

/**
 * T2-C 1.1 — C3 : {@code GET /partners/{p}/tickets/events/{e}/types} rendait 500.
 *
 * <p><strong>Les deux causes, sur la meme ligne.</strong>
 * {@code TicketManagementService:49} faisait
 * {@code configs.findByEventId(event).orElseThrow()} : un evenement sans
 * configuration de vente -- l'etat NORMAL juste apres sa creation -- levait un
 * {@code NoSuchElementException} que rien ne rattrapait. En production
 * l'evenement a ete cree a 13:33:39 et les trois 500 sont tombes entre 13:33 et
 * 13:35, avant que la configuration n'existe. Seconde cause : le
 * {@code SecurityException} de discordance de partenaire, lui aussi non mappe,
 * qui rendait 500 au lieu de 403 -- sur TOUTES les routes du controleur
 * partenaire, pas seulement celle-ci.</p>
 */
class TicketTypesWithoutSaleConfigurationTest {

    private final SpringTicketSaleConfigurationRepository configs = mock(SpringTicketSaleConfigurationRepository.class);
    private final SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);
    private final TicketManagementService service = service();

    private static final String EVENT = "88266aca-b596-4c4e-ab3e-b913aeadd4c0";
    private static final String PARTNER = "d37633a9-3547-461a-9c93-b40b49f0649c";

    /** La cause exacte de C3 : un evenement qui n'a pas encore de billetterie. */
    @Test
    void anEventWithoutASaleConfigurationAnswersAnEmptyList() {
        when(configs.findByEventId(EVENT)).thenReturn(Optional.empty());

        List<TicketTypeEntity> answer = service.typesForPartnerEvent(EVENT, PARTNER);

        assertTrue(answer.isEmpty(), "un evenement sans billetterie n'a rien a vendre");
        verify(types, never()).findBySaleConfigurationId(any());
    }

    /** Une billetterie existante est rendue telle quelle : aucune regression. */
    @Test
    void anEventWithASaleConfigurationStillAnswersItsTypes() {
        UUID configurationId = UUID.randomUUID();
        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setId(configurationId);
        configuration.setEventId(EVENT);
        configuration.setPartnerId(PARTNER);
        when(configs.findByEventId(EVENT)).thenReturn(Optional.of(configuration));
        TicketTypeEntity type = new TicketTypeEntity();
        when(types.findBySaleConfigurationId(configurationId)).thenReturn(List.of(type));

        assertEquals(1, service.typesForPartnerEvent(EVENT, PARTNER).size());
    }

    /**
     * Le refus est lu AVANT la liste : un partenaire etranger n'obtient pas une
     * liste vide qui lui laisserait croire que l'evenement n'a pas de billets.
     */
    @Test
    void aForeignPartnerIsRefusedAndNotGivenAnEmptyList() {
        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setId(UUID.randomUUID());
        configuration.setEventId(EVENT);
        configuration.setPartnerId(PARTNER);
        when(configs.findByEventId(EVENT)).thenReturn(Optional.of(configuration));

        assertThrows(SecurityException.class,
                () -> service.typesForPartnerEvent(EVENT, "00000000-0000-0000-0000-000000000000"));
    }

    /** Seconde cause : ce refus devient 403, et plus 500. */
    @Test
    void anAuthorisationRefusalIsRenderedAsForbidden() {
        var response = new TicketBusinessExceptionHandlerProbe()
                .forbidden(new SecurityException("Partner mismatch"));

        assertEquals(HttpStatus.FORBIDDEN, response.status());
        assertEquals("TICKET_ACCESS_DENIED", response.code());
        // Le message rendu ne dit ni quel partenaire ni quel evenement.
        assertFalse(response.detail().contains("mismatch"));
        assertFalse(response.detail().contains(PARTNER));
    }

    /** Un identifiant inconnu devient 404, et plus 500. */
    @Test
    void anUnknownResourceIsRenderedAsNotFound() {
        var response = new TicketBusinessExceptionHandlerProbe()
                .notFound(new NoSuchElementException("No value present"));

        assertEquals(HttpStatus.NOT_FOUND, response.status());
        assertEquals("TICKET_RESOURCE_NOT_FOUND", response.code());
    }

    private TicketManagementService service() {
        return new TicketManagementService(configs, types,
                mock(com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository.class));
    }

    /** Lit le statut et le code que rend le gestionnaire, sans contexte Spring. */
    private static final class TicketBusinessExceptionHandlerProbe {
        private final TicketBusinessExceptionHandler handler = new TicketBusinessExceptionHandler();

        Rendered forbidden(SecurityException exception) { return invoke("forbidden", exception, SecurityException.class); }
        Rendered notFound(NoSuchElementException exception) { return invoke("notFound", exception, NoSuchElementException.class); }

        private Rendered invoke(String name, Exception exception, Class<?> parameter) {
            try {
                var method = TicketBusinessExceptionHandler.class.getDeclaredMethod(name, parameter);
                method.setAccessible(true);
                var response = (org.springframework.http.ResponseEntity<?>) method.invoke(handler, exception);
                var problem = (TicketBusinessExceptionHandler.Problem) response.getBody();
                return new Rendered(HttpStatus.valueOf(response.getStatusCode().value()),
                        problem.code(), problem.detail());
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    private record Rendered(HttpStatus status, String code, String detail) {}
}
