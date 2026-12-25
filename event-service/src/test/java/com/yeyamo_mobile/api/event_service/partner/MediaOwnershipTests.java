package com.yeyamo_mobile.api.event_service.partner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.sun.net.httpserver.HttpServer;
import com.yeyamo_mobile.api.event_service.exception.ApiException;

/**
 * Les médias d'un événement de partenaire doivent exister, lui appartenir, être
 * d'un type affichable et être utilisables.
 *
 * <p>Le client est mis à l'épreuve contre un vrai serveur HTTP local plutôt que contre
 * une doublure : c'est la seule façon de vérifier qu'un 404 est traité comme un refus
 * et une panne comme une indisponibilité.</p>
 */
class MediaOwnershipTests {

    private static final UUID MINE = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID SOMEONE_ELSE = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID A_VIDEO = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID PROCESSING = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID ABSENT = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID AN_AUDIO = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID VIDEO_PENDING_THUMBNAIL = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID SOMEONE_ELSES_VIDEO = UUID.fromString("88888888-8888-4888-8888-888888888888");

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Une image qui m'appartient et qui est prête est acceptée")
    void myOwnReadyImageIsAccepted() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatCode(() -> client.requireOwnedMedia(List.of(MINE), "owner-1")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("L'image d'un autre compte est refusée, et son identifiant est nommé")
    void someoneElsesImageIsRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(MINE, SOMEONE_ELSE), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException failure = (ApiException) thrown;
                    assertThat(failure.getCode()).isEqualTo("EVENT_MEDIA_INVALID");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getDetails())
                            .isEqualTo(Map.of("mediaIds", List.of(SOMEONE_ELSE.toString())));
                });
    }

    /**
     * DÉCISION RENVERSÉE PAR T2-D 4.1.
     *
     * <p>Cette vérification affirmait « une vidéo est refusée : un événement
     * n'affiche que des images ». C'était bien le comportement, et c'était la
     * cause du refus E4 : un organisateur ne pouvait pas présenter son événement
     * par une vidéo, alors que media-service les accepte depuis toujours. Le
     * refus venait de ce client, pas du service des médias.</p>
     *
     * <p>La règle est maintenant l'inverse, et c'est ce que vérifie ce test. Ce
     * qui reste refusé -- le son seul, un document -- est vérifié par
     * {@link #audioIsStillRefused}.</p>
     */
    @Test
    @DisplayName("Une vidéo qui m'appartient est acceptée (T2-D 4.1)")
    void myOwnReadyVideoIsAccepted() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatCode(() -> client.requireOwnedMedia(List.of(A_VIDEO), "owner-1"))
                .doesNotThrowAnyException();
    }

    /**
     * Une vidéo dont la vignette n'est pas encore prête est acceptée elle aussi.
     *
     * <p>Elle est produite APRÈS la réponse d'envoi : l'exiger ici refuserait un
     * événement créé juste après le téléversement, pour une raison que
     * l'organisateur ne peut ni comprendre ni corriger.</p>
     */
    @Test
    @DisplayName("Une vidéo dont la vignette est en attente est acceptée")
    void aVideoWhoseThumbnailIsPendingIsAccepted() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatCode(() -> client.requireOwnedMedia(List.of(VIDEO_PENDING_THUMBNAIL), "owner-1"))
                .doesNotThrowAnyException();
    }

    /** Le son seul reste refusé : une page d'événement n'a rien à en montrer. */
    @Test
    @DisplayName("Un fichier audio reste refusé")
    void audioIsStillRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(AN_AUDIO), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).getCode()).isEqualTo("EVENT_MEDIA_INVALID"));
    }

    /** La vidéo d'un autre compte reste refusée, comme son image. */
    @Test
    @DisplayName("La vidéo d'un autre compte est refusée")
    void someoneElsesVideoIsRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(SOMEONE_ELSES_VIDEO), "owner-1"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("Une image encore en traitement est refusée")
    void unprocessedImageIsRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(PROCESSING), "owner-1"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("Un média inexistant est un refus, pas une panne")
    void missingMediaIsARefusalNotAnOutage() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(ABSENT), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    @DisplayName("media-service muet : 503, l'écriture est refusée et non acceptée à l'aveugle")
    void silentMediaServiceGivesUnavailable() throws IOException {
        server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/internal/media", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        MediaOwnershipClient client = new MediaOwnershipClient(
                "http://localhost:" + server.getAddress().getPort(), "jeton-de-test");

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(MINE), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException failure = (ApiException) thrown;
                    assertThat(failure.getCode()).isEqualTo("DEPENDENCY_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("Sans jeton interne, aucun appel n'est tenté et l'écriture est refusée")
    void withoutTokenNoCallIsMade() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/internal/media", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        MediaOwnershipClient client = new MediaOwnershipClient(
                "http://localhost:" + server.getAddress().getPort(), "  ");

        assertThatThrownBy(() -> client.requireOwnedMedia(List.of(MINE), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).getCode())
                        .isEqualTo("DEPENDENCY_UNAVAILABLE"));
        assertThat(calls.get()).isZero();
    }

    @Test
    @DisplayName("Une liste vide ne déclenche aucun appel")
    void emptyListIsANoOp() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/internal/media", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        MediaOwnershipClient client = new MediaOwnershipClient(
                "http://localhost:" + server.getAddress().getPort(), "jeton-de-test");

        client.requireOwnedMedia(List.of(), "owner-1");
        client.requireOwnedMedia(null, "owner-1");

        assertThat(calls.get()).isZero();
    }

    /** Un media-service de substitution, qui répond comme le vrai. */
    private MediaOwnershipClient clientAgainstStub() throws IOException {
        server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/internal/media", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = switch (path) {
                case "/internal/media/" + "11111111-1111-4111-8111-111111111111" + "/summary" ->
                        summary(MINE, "owner-1", "READY", "PUBLIC", "IMAGE");
                case "/internal/media/" + "22222222-2222-4222-8222-222222222222" + "/summary" ->
                        summary(SOMEONE_ELSE, "owner-9", "READY", "PUBLIC", "IMAGE");
                case "/internal/media/" + "33333333-3333-4333-8333-333333333333" + "/summary" ->
                        summary(A_VIDEO, "owner-1", "READY", "PUBLIC", "VIDEO");
                case "/internal/media/" + "44444444-4444-4444-8444-444444444444" + "/summary" ->
                        summary(PROCESSING, "owner-1", "PROCESSING", "UNAVAILABLE", "IMAGE");
                case "/internal/media/" + "66666666-6666-4666-8666-666666666666" + "/summary" ->
                        summary(AN_AUDIO, "owner-1", "READY", "PUBLIC", "AUDIO");
                case "/internal/media/" + "77777777-7777-4777-8777-777777777777" + "/summary" ->
                        summary(VIDEO_PENDING_THUMBNAIL, "owner-1", "READY", "PUBLIC", "VIDEO", "PENDING");
                case "/internal/media/" + "88888888-8888-4888-8888-888888888888" + "/summary" ->
                        summary(SOMEONE_ELSES_VIDEO, "owner-9", "READY", "PUBLIC", "VIDEO");
                default -> null;
            };
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return new MediaOwnershipClient("http://localhost:" + server.getAddress().getPort(), "jeton-de-test");
    }

    /** Un resume SANS `thumbnailStatus` : c'est un ajout, et son absence doit passer. */
    private static String summary(UUID id, String owner, String status, String visibility, String type) {
        return """
                {"id":"%s","ownerId":"%s","status":"%s","visibility":"%s","mediaType":"%s"}"""
                .formatted(id, owner, status, visibility, type);
    }

    /** Le meme resume, avec l'etat de la vignette (T2-D 4.2). */
    private static String summary(UUID id, String owner, String status, String visibility, String type,
            String thumbnailStatus) {
        return """
                {"id":"%s","ownerId":"%s","status":"%s","visibility":"%s","mediaType":"%s","thumbnailStatus":"%s"}"""
                .formatted(id, owner, status, visibility, type, thumbnailStatus);
    }
}
