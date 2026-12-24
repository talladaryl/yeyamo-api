package com.yeyamo_mobile.api.event_service.enums;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * T2-C — Un EVENEMENT n'a ni inscription ni groupe (decision de Daryl).
 *
 * <p><strong>Pourquoi le serveur et pas seulement l'ecran.</strong> Retirer les
 * boutons suffit pour la personne qui utilise l'application, pas pour quelqu'un
 * qui appelle l'API directement : {@code POST /events/{id}/registrations} aurait
 * continue d'inscrire a un evenement sans qu'aucun billet ne soit emis, et
 * {@code GET /messaging/outings/{id}/group} aurait continue de servir le groupe
 * d'un evenement. Les deux refus sont donc poses cote serveur.</p>
 *
 * <p><strong>Ce qui n'est pas touche.</strong> Les inscriptions deja
 * enregistrees -- trois pour l'evenement du test 2 -- restent en base, comptees
 * par {@code registered_count}, et ne donnent droit a aucun billet. Le groupe
 * deja cree reste dans la messagerie de ses membres. Seuls les chemins NOUVEAUX
 * sont fermes.</p>
 */
class AnEventHasNoRegistrationsTest {

    /** Les deux ecritures d'inscription passent par la meme garde. */
    @Test
    void bothRegistrationPathsAreGuarded() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"));
        String register = method(service, "public EventResponse register(UUID eventId, String userId) {");
        String unregister = method(service, "public EventResponse unregister(UUID eventId, String userId) {");

        assertTrue(register.contains("requireOuting(event);"), "POST /registrations doit refuser un evenement");
        assertTrue(unregister.contains("requireOuting(event);"), "DELETE /registrations doit refuser un evenement");
    }

    /** Le refus porte le code et le message exacts demandes. */
    @Test
    void theRefusalCarriesTheAgreedCodeAndMessage() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"));
        assertTrue(service.contains("\"USE_TICKETS\""));
        assertTrue(service.contains("Cet evenement fonctionne avec des billets. Utilisez Obtenir un billet."));
        // 409 : la demande est bien formee, c'est le modele de l'activite qui la refuse.
        String guard = method(service, "private void requireOuting(Event event) {");
        assertTrue(guard.contains("HttpStatus.CONFLICT"));
        assertTrue(guard.contains("ActivityKind.EVENT"), "la garde doit tester le TYPE, pas le statut");
    }

    /** Une sortie n'est pas affectee : la garde ne se declenche que sur EVENT. */
    @Test
    void anOutingIsNotAffected() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"));
        String guard = method(service, "private void requireOuting(Event event) {");
        assertFalse(guard.contains("ActivityKind.OUTING"),
                "aucune condition sur OUTING : seule la valeur EVENT refuse");
    }

    /** messaging-service lit le type au lieu de le rededuire. */
    @Test
    void messagingReadsTheKindInsteadOfDuplicatingTheRule() {
        String roster = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/controller/InternalEventParticipantsController.java"));
        assertTrue(roster.contains("event.activityKind().name()"),
                "le roster interne doit porter le type de l'activite");
    }

    private String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, "methode introuvable : " + signature);
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new IllegalStateException("corps non termine : " + signature);
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
