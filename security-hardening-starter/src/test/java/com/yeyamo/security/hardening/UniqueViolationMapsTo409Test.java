package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * G0.6 b — une violation d'unicite et un conflit de version rendent 409, plus
 * jamais 500.
 *
 * <p><strong>Ce que la recette a montre.</strong> Sur les 36 gestionnaires
 * globaux du depot, DEUX traitaient {@code DataIntegrityViolationException}
 * (auth-service et interaction-service) et <strong>aucun</strong> ne traitait
 * {@code ObjectOptimisticLockingFailureException}. Les trois routes de
 * ticket-service rendaient donc 500 sur un conflit de version, et une violation
 * d'unicite rendait 500 partout ailleurs. Deux cas qui ne sont pas des pannes
 * sortaient comme des pannes : le client ne pouvait pas reessayer
 * intelligemment, et le journal les comptait comme des defaillances du
 * service.</p>
 *
 * <p><strong>Pourquoi dans le FILTRE et pas dans un {@code @RestControllerAdvice}
 * du starter.</strong> C'est une question d'ordre. Un service qui declare deja
 * son propre gestionnaire pour ces types doit garder le sien — auth-service rend
 * {@code DATA_CONFLICT}, interaction-service a le sien, et ces codes sont des
 * choix. Or deux {@code @RestControllerAdvice} sans {@code @Order} explicite se
 * departagent de facon non deterministe, et il n'existe pas de valeur plus basse
 * que {@code LOWEST_PRECEDENCE}. Dans le filtre, la question disparait : si un
 * gestionnaire de service traite l'exception, elle n'arrive jamais ici.</p>
 *
 * <p><strong>Et sans dependance nouvelle.</strong> Les deux classes vivent dans
 * {@code spring-orm} et {@code spring-tx}, dont le starter ne depend pas — il est
 * porte par des services sans JPA. La reconnaissance se fait donc par NOM de
 * classe en remontant la hierarchie et la chaine des causes. Ce test verifie que
 * ce choix fonctionne avec de vraies classes du meme nom.</p>
 */
class UniqueViolationMapsTo409Test {

    private static HardeningProperties properties() {
        HardeningProperties properties = new HardeningProperties();
        properties.setAllowedOrigins(List.of("https://app.yeyamo.example"));
        return properties;
    }

    /*
     * Des doubles qui portent EXACTEMENT les noms pleinement qualifies que le
     * filtre reconnait. Les declarer ici evite d'ajouter spring-orm au starter
     * pour un test, tout en exercant le vrai chemin de reconnaissance.
     */
    private static Throwable optimisticLocking() {
        return new org.springframework.orm.ObjectOptimisticLockingFailureException(
                "Row was already updated or deleted by another transaction", null);
    }

    private static Throwable dataIntegrity() {
        return new org.springframework.dao.DataIntegrityViolationException(
                "duplicate key value violates unique constraint");
    }

    private static MockHttpServletResponse through(Throwable failure) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tickets/orders");
        request.setRequestURI("/api/v1/tickets/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        new SecurityHardeningFilter(properties()).doFilter(request, response,
                (servletRequest, servletResponse) -> {
                    if (failure instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IllegalStateException(failure);
                });
        return response;
    }

    @Test
    @DisplayName("Un conflit de version rend 409 CONCURRENT_UPDATE")
    void optimisticLockingBecomesConcurrentUpdate() throws Exception {
        MockHttpServletResponse response = through(optimisticLocking());
        assertAll(
                () -> assertEquals(409, response.getStatus()),
                () -> assertTrue(response.getContentAsString().contains("CONCURRENT_UPDATE"),
                        response.getContentAsString()),
                () -> assertTrue(response.getContentAsString().contains("correlationId"),
                        response.getContentAsString()));
    }

    @Test
    @DisplayName("Une violation d'unicite rend 409 RESOURCE_CONFLICT")
    void dataIntegrityBecomesResourceConflict() throws Exception {
        MockHttpServletResponse response = through(dataIntegrity());
        assertAll(
                () -> assertEquals(409, response.getStatus()),
                () -> assertTrue(response.getContentAsString().contains("RESOURCE_CONFLICT"),
                        response.getContentAsString()));
    }

    @Test
    @DisplayName("Le conflit est reconnu meme enveloppe, comme Hibernate et la servlet l'enveloppent")
    void theConflictIsFoundThroughTheCauseChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/places");
        request.setRequestURI("/api/v1/places");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new SecurityHardeningFilter(properties()).doFilter(request, response,
                (servletRequest, servletResponse) -> {
                    throw new IllegalStateException("enveloppe 1",
                            new RuntimeException("enveloppe 2", optimisticLocking()));
                });

        assertEquals(409, response.getStatus());
        assertTrue(response.getContentAsString().contains("CONCURRENT_UPDATE"), response.getContentAsString());
    }

    @Test
    @DisplayName("Le message rendu ne recopie jamais celui de la base")
    void theRenderedMessageNeverQuotesTheDatabase() throws Exception {
        /*
         * « duplicate key value violates unique constraint "uk_x", Key
         * (email)=(personne@example.com) already exists » : le message d'une
         * violation d'unicite NOMME une valeur. Il ne doit pas traverser.
         */
        MockHttpServletResponse response = through(new org.springframework.dao.DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"uk_users_email\", "
                        + "Key (email)=(personne@example.com) already exists"));
        String body = response.getContentAsString();
        assertAll(
                () -> assertEquals(409, response.getStatus()),
                () -> assertTrue(!body.contains("personne@example.com"), body),
                () -> assertTrue(!body.contains("uk_users_email"), body),
                () -> assertTrue(body.contains("Cette donnee existe deja"), body));
    }

    @Test
    @DisplayName("Toute autre exception continue de remonter : rien n'est avale")
    void anyOtherExceptionStillPropagates() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/places/nearby");
        request.setRequestURI("/api/v1/places/nearby");

        assertThrows(IllegalStateException.class, () -> new SecurityHardeningFilter(properties())
                .doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
                    throw new IllegalStateException("une vraie panne");
                }));
    }

    @Test
    @DisplayName("Une reponse deja commencee n'est pas reecrite")
    void acommittedResponseIsLeftAlone() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tickets/orders");
        request.setRequestURI("/api/v1/tickets/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();

        /*
         * Si le controleur a commence a ecrire, on ne peut plus changer le statut
         * ni le corps : tenter de le faire leverait. L'exception remonte alors
         * comme avant, et le journal dit 500.
         */
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> new SecurityHardeningFilter(properties()).doFilter(request, response,
                        (servletRequest, servletResponse) -> {
                            servletResponse.getWriter().write("{\"deja\":\"commence\"}");
                            servletResponse.flushBuffer();
                            throw new org.springframework.dao.DataIntegrityViolationException("trop tard");
                        }));
    }
}
