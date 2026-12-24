package com.yeyamo_mobile.api.content_service.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

/**
 * H1.2 - La page de profil ne tombe plus quand user-service refuse.
 *
 * <p><strong>L'incident.</strong> {@code canSeeAuthorContent} levait
 * {@code UPSTREAM_UNAVAILABLE} des que {@code /internal/users/social/content-access}
 * echouait, et {@code GlobalExceptionHandler} le rendait en 503. Comme la route
 * interne de user-service refusait tout appel, ouvrir le profil d'un autre
 * compte rendait 503 pour la page entiere -- alors que son en-tete, servi par
 * une autre route, etait nomme et complet.</p>
 *
 * <p><strong>Ce qui ne change pas.</strong> Le contenu prive reste ferme : la
 * degradation rend « pas d'acces », jamais « acces ». Et
 * {@code getHiddenAccountIds}, qui sert la liste des vues d'une story, garde son
 * refus ferme, parce que rendre cette liste sans ses exclusions montrerait a
 * l'auteur des comptes qu'il a bloques.</p>
 */
class ContentAccessDegradesWithoutFailingTest {

    private static final String VIEWER = "viewer-1";
    private static final String AUTHOR = "author-1";

    /** En panne et sans decision connue : contenu ferme, et AUCUNE exception. */
    @Test
    void withoutAnyKnownDecisionTheContentStaysClosed() {
        UserServiceClient client = new UserServiceClient(new RefusingTemplate(), "http://user-service:8086",
                "token", new MovingClock());

        assertFalse(client.canSeeAuthorContent(VIEWER, AUTHOR),
                "le contenu doit rester ferme quand la regle est inconnue");
    }

    /**
     * En panne, la derniere decision connue sert.
     *
     * <p>C'est ce qui fait qu'un profil visite il y a moins de cinq minutes
     * continue de s'ouvrir pendant une panne.</p>
     */
    @Test
    void theLastKnownDecisionIsServedDuringAnOutage() {
        SwitchableTemplate template = new SwitchableTemplate(true);
        MovingClock clock = new MovingClock();
        UserServiceClient client = new UserServiceClient(template, "http://user-service:8086", "token", clock);

        assertTrue(client.canSeeAuthorContent(VIEWER, AUTHOR));
        assertEquals(1, template.calls);

        clock.advance(Duration.ofMinutes(6));
        template.failing = true;

        assertTrue(client.canSeeAuthorContent(VIEWER, AUTHOR),
                "la derniere decision connue doit continuer a ouvrir le profil");
        assertEquals(2, template.calls, "la decision perimee doit bien avoir ete redemandee");
    }

    /** Une decision connue evite un appel pendant cinq minutes. */
    @Test
    void theDecisionIsKeptForFiveMinutes() {
        SwitchableTemplate template = new SwitchableTemplate(true);
        MovingClock clock = new MovingClock();
        UserServiceClient client = new UserServiceClient(template, "http://user-service:8086", "token", clock);

        client.canSeeAuthorContent(VIEWER, AUTHOR);
        clock.advance(Duration.ofMinutes(4));
        client.canSeeAuthorContent(VIEWER, AUTHOR);
        assertEquals(1, template.calls, "a quatre minutes, la decision est encore fraiche");

        clock.advance(Duration.ofMinutes(2));
        client.canSeeAuthorContent(VIEWER, AUTHOR);
        assertEquals(2, template.calls, "a six minutes, elle doit etre redemandee");
    }

    /** Un refus connu reste un refus : la degradation n'ouvre jamais. */
    @Test
    void aKnownRefusalStaysARefusal() {
        SwitchableTemplate template = new SwitchableTemplate(false);
        MovingClock clock = new MovingClock();
        UserServiceClient client = new UserServiceClient(template, "http://user-service:8086", "token", clock);

        assertFalse(client.canSeeAuthorContent(VIEWER, AUTHOR));
        clock.advance(Duration.ofMinutes(6));
        template.failing = true;
        assertFalse(client.canSeeAuthorContent(VIEWER, AUTHOR));
    }

    /** Son propre contenu n'a jamais besoin d'un appel. */
    @Test
    void anAuthorAlwaysSeesTheirOwnContent() {
        RefusingTemplate template = new RefusingTemplate();
        UserServiceClient client = new UserServiceClient(template, "http://user-service:8086",
                "token", new MovingClock());

        assertTrue(client.canSeeAuthorContent(AUTHOR, AUTHOR));
        assertEquals(0, template.calls);
    }

    /** Un RestTemplate qui echoue toujours. */
    static class RefusingTemplate extends RestTemplate {
        int calls;

        @Override
        public <T> ResponseEntity<T> exchange(String url, org.springframework.http.HttpMethod method,
                org.springframework.http.HttpEntity<?> request, Class<T> responseType, Object... variables) {
            calls++;
            throw HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized",
                    new org.springframework.http.HttpHeaders(), new byte[0], null);
        }
    }

    /** Un RestTemplate qui repond, puis echoue sur commande. */
    static class SwitchableTemplate extends RestTemplate {
        private final boolean allowed;
        boolean failing;
        int calls;

        SwitchableTemplate(boolean allowed) { this.allowed = allowed; }

        @SuppressWarnings("unchecked")
        @Override
        public <T> ResponseEntity<T> exchange(String url, org.springframework.http.HttpMethod method,
                org.springframework.http.HttpEntity<?> request, Class<T> responseType, Object... variables) {
            calls++;
            if (failing) {
                throw HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized",
                        new org.springframework.http.HttpHeaders(), new byte[0], null);
            }
            try {
                var constructor = responseType.getDeclaredConstructors()[0];
                constructor.setAccessible(true);
                return (ResponseEntity<T>) ResponseEntity.ok(constructor.newInstance(allowed));
            } catch (ReflectiveOperationException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    /** Une horloge que le test fait avancer. */
    static final class MovingClock implements Supplier<Instant> {
        private Instant now = Instant.parse("2026-12-24T10:00:00Z");
        void advance(Duration by) { now = now.plus(by); }
        public Instant get() { return now; }
    }
}
