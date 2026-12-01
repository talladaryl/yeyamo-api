package com.yeyamo.security.hardening.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Le garde des paiements, et surtout ce qu'il <strong>ne</strong> ferme pas (R2 lot B).
 *
 * <p>L'invariant qui rend ce mecanisme sans danger : <strong>une route non annotee n'est
 * jamais refusee</strong>. Si cette propriete tombe, le defaut n'est pas « un paiement
 * passe » — ce qui se verrait — mais « une route de lecture est fermee », ce qui ne se voit
 * qu'au moment ou un utilisateur essaie de consulter sa commande passee. D'ou la place de
 * ce test en premier, et son nom.</p>
 */
class RequiresPaymentsInterceptorTests {

    /**
     * Un mapper NU, volontairement.
     *
     * <p>Un `new ObjectMapper()` sans `JavaTimeModule` refuse `Instant`, donc refuse
     * d'ecrire `ErrorResponse`. C'est ce qui a fait echouer ce test avant que
     * `RequiresPaymentsInterceptor.usableFor` existe : la reponse d'erreur explosait en
     * cours d'ecriture et le client recevait 500 au lieu de 409. En le gardant nu, ce
     * test continue de verifier que le garde se protege lui-meme.</p>
     */
    private final ObjectMapper mapper = new ObjectMapper();

    // ---- Les controleurs de test ----------------------------------------

    /** Une route sans aucune annotation : lecture d'une commande passee, par exemple. */
    @RestController
    static class PlainController {
        @PostMapping("/anything")
        public String handle() {
            return "ok";
        }
    }

    /** Un encaissement : acompte, commande d'oeuvre, remboursement. */
    @RestController
    static class CashInController {
        @PostMapping("/pay")
        @RequiresPayments
        public String handle() {
            return "ok";
        }

        @PostMapping("/refunds")
        @RequiresPayments(PaymentFeature.CASH_IN)
        public String refund() {
            return "ok";
        }
    }

    /** Un billet payant. */
    @RestController
    static class PaidTicketController {
        @PostMapping("/orders")
        @RequiresPayments(PaymentFeature.PAID_TICKET)
        public String handle() {
            return "ok";
        }
    }

    /** L'annotation posee sur la classe couvre toutes ses methodes. */
    @RestController
    @RequiresPayments(PaymentFeature.PAID_TICKET)
    static class AnnotatedClassController {
        @PostMapping("/a")
        public String a() {
            return "ok";
        }

        /** Sauf si la methode en decide autrement. */
        @PostMapping("/b")
        @RequiresPayments(PaymentFeature.CASH_IN)
        public String b() {
            return "ok";
        }
    }

    private static HandlerMethod handlerFor(Object controller, String methodName) {
        for (Method method : controller.getClass().getDeclaredMethods()) {
            if (method.getName().equals(methodName)) {
                return new HandlerMethod(controller, method);
            }
        }
        throw new IllegalArgumentException("methode introuvable : " + methodName);
    }

    private boolean run(boolean paymentsEnabled, HandlerMethod handler, MockHttpServletResponse response)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/pay");
        request.addHeader("X-Correlation-ID", "corr-1");
        return new RequiresPaymentsInterceptor(paymentsEnabled, mapper)
                .preHandle(request, response, handler);
    }

    // ---- 1. L'invariant -------------------------------------------------

    @Nested
    @DisplayName("Une route NON annotee")
    class WithoutAnnotation {

        @Test
        @DisplayName("passe quand les paiements sont fermes")
        void passesWhenPaymentsAreClosed() throws Exception {
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertTrue(run(false, handlerFor(new PlainController(), "handle"), response),
                    "une route sans @RequiresPayments ne doit JAMAIS etre refusee : "
                            + "sinon fermer le paiement fermerait aussi les lectures");
            assertEquals(200, response.getStatus());
            assertEquals("", response.getContentAsString(), "aucun corps d'erreur ne doit etre ecrit");
        }

        @Test
        @DisplayName("passe aussi quand les paiements sont ouverts")
        void passesWhenPaymentsAreOpen() throws Exception {
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertTrue(run(true, handlerFor(new PlainController(), "handle"), response));
        }

        @Test
        @DisplayName("passe meme si le chemin ressemble a un paiement")
        void pathShapeIsIrrelevant() throws Exception {
            // C'est tout l'interet de l'annotation : aucun motif d'URL n'intervient.
            MockHttpServletRequest request =
                    new MockHttpServletRequest("GET", "/api/v1/payments/transactions/42");
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertTrue(new RequiresPaymentsInterceptor(false, mapper)
                    .preHandle(request, response, handlerFor(new PlainController(), "handle")));
            assertEquals(200, response.getStatus());
        }
    }

    // ---- 2. Ce qui est refuse, et comment -------------------------------

    @Nested
    @DisplayName("Un encaissement annote")
    class CashIn {

        @Test
        @DisplayName("est refuse en 409 PAYMENTS_DISABLED quand les paiements sont fermes")
        void refusedWithConflict() throws Exception {
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertFalse(run(false, handlerFor(new CashInController(), "handle"), response));
            assertEquals(409, response.getStatus());
            assertTrue(response.getContentAsString().contains("PAYMENTS_DISABLED"));
            // Le message doit dire ce qui reste possible, pas seulement ce qui a echoue.
            assertTrue(response.getContentAsString().contains("sans acompte"));
            assertEquals("application/json", response.getContentType().split(";")[0]);
        }

        @Test
        @DisplayName("passe quand les paiements sont ouverts")
        void passesWhenOpen() throws Exception {
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertTrue(run(true, handlerFor(new CashInController(), "handle"), response));
            assertEquals(200, response.getStatus());
        }

        @Test
        @DisplayName("le remboursement est traite comme un encaissement")
        void refundIsCashIn() throws Exception {
            // Rembourser passe par l'agregateur autant qu'encaisser.
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertFalse(run(false, handlerFor(new CashInController(), "refund"), response));
            assertEquals(409, response.getStatus());
        }
    }

    @Nested
    @DisplayName("Un billet payant annote")
    class PaidTicket {

        @Test
        @DisplayName("est refuse en 422 PAID_TICKETS_DISABLED")
        void refusedWithUnprocessable() throws Exception {
            // 422 et non 409 : la demande elle-meme est irrecevable, il n'y a pas de
            // parcours de remplacement comme pour une offre.
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertFalse(run(false, handlerFor(new PaidTicketController(), "handle"), response));
            assertEquals(422, response.getStatus());
            assertTrue(response.getContentAsString().contains("PAID_TICKETS_DISABLED"));
            assertTrue(response.getContentAsString().contains("gratuits"));
        }
    }

    // ---- 3. Classe contre methode ---------------------------------------

    @Nested
    @DisplayName("L'annotation de classe")
    class OnClass {

        @Test
        @DisplayName("couvre une methode non annotee")
        void coversPlainMethod() throws Exception {
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertFalse(run(false, handlerFor(new AnnotatedClassController(), "a"), response));
            assertEquals(422, response.getStatus());
        }

        @Test
        @DisplayName("cede a l'annotation de la methode")
        void methodWins() throws Exception {
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertFalse(run(false, handlerFor(new AnnotatedClassController(), "b"), response));
            assertEquals(409, response.getStatus(), "la methode declare CASH_IN, donc 409");
        }
    }

    // ---- 4. Ce qui n'est pas une methode de controleur -------------------

    @Test
    @DisplayName("Une cible qui n'est pas une methode de controleur passe")
    void nonHandlerMethodPasses() throws Exception {
        // Ressource statique, page d'erreur, redirection : rien a refuser.
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/favicon.ico");
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertTrue(new RequiresPaymentsInterceptor(false, mapper)
                .preHandle(request, response, new Object()));
    }

    // ---- 5. Le contrat des deux codes -----------------------------------

    @Test
    @DisplayName("Les deux refus portent les codes et statuts attendus du mobile")
    void theContractWithTheMobile() {
        // Ces chaines sont dans src/services/api/server-error-codes.ts du mobile, et
        // `Record<TranslatedErrorCode, string>` y impose une phrase pour chacune. Les
        // renommer ici sans y toucher laisserait le mobile afficher un message par defaut.
        assertEquals("PAYMENTS_DISABLED", PaymentFeature.CASH_IN.code());
        assertEquals(409, PaymentFeature.CASH_IN.status().value());
        assertEquals("PAID_TICKETS_DISABLED", PaymentFeature.PAID_TICKET.code());
        assertEquals(422, PaymentFeature.PAID_TICKET.status().value());
    }

    @Test
    @DisplayName("Le defaut de l'annotation est CASH_IN")
    void defaultFeatureIsCashIn() throws Exception {
        RequiresPayments annotation = CashInController.class
                .getDeclaredMethod("handle")
                .getAnnotation(RequiresPayments.class);
        assertEquals(PaymentFeature.CASH_IN, annotation.value());
    }
}
