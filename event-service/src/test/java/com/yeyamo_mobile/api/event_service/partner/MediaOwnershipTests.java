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
 * Les images d'un événement de partenaire doivent exister, lui appartenir, être des
 * images et être utilisables.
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

        assertThatCode(() -> client.requireOwnedImages(List.of(MINE), "owner-1")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("L'image d'un autre compte est refusée, et son identifiant est nommé")
    void someoneElsesImageIsRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedImages(List.of(MINE, SOMEONE_ELSE), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> {
                    ApiException failure = (ApiException) thrown;
                    assertThat(failure.getCode()).isEqualTo("EVENT_MEDIA_INVALID");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(failure.getDetails())
                            .isEqualTo(Map.of("mediaIds", List.of(SOMEONE_ELSE.toString())));
                });
    }

    @Test
    @DisplayName("Une vidéo est refusée : un événement n'affiche que des images")
    void videoIsRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedImages(List.of(A_VIDEO), "owner-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).getCode()).isEqualTo("EVENT_MEDIA_INVALID"));
    }

    @Test
    @DisplayName("Une image encore en traitement est refusée")
    void unprocessedImageIsRefused() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedImages(List.of(PROCESSING), "owner-1"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("Un média inexistant est un refus, pas une panne")
    void missingMediaIsARefusalNotAnOutage() throws IOException {
        MediaOwnershipClient client = clientAgainstStub();

        assertThatThrownBy(() -> client.requireOwnedImages(List.of(ABSENT), "owner-1"))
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

        assertThatThrownBy(() -> client.requireOwnedImages(List.of(MINE), "owner-1"))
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

        assertThatThrownBy(() -> client.requireOwnedImages(List.of(MINE), "owner-1"))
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

        client.requireOwnedImages(List.of(), "owner-1");
        client.requireOwnedImages(null, "owner-1");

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

    private static String summary(UUID id, String owner, String status, String visibility, String type) {
        return """
                {"id":"%s","ownerId":"%s","status":"%s","visibility":"%s","mediaType":"%s"}"""
                .formatted(id, owner, status, visibility, type);
    }
}
