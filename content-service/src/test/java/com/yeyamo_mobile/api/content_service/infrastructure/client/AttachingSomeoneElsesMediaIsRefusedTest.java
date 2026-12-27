package com.yeyamo_mobile.api.content_service.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;
import com.yeyamo_mobile.api.content_service.application.ContentException;

/**
 * AP 1.2 - Rattacher le media de quelqu'un d'autre est refuse.
 *
 * <p><strong>Le defaut ferme.</strong> {@code PostApplicationService:80} passait
 * {@code c.mediaIds()} directement a {@code Post.draft} et {@code StoryService}
 * faisait de meme avec son {@code mediaId} : AUCUN des deux ne verifiait a qui
 * appartenait le media. Il suffisait d'avoir vu un identifiant passer dans une URL
 * de contenu -- {@code /api/v1/media/<id>/content} -- pour republier la photo de
 * son auteur sous son propre nom. C'est le chemin le plus emprunte de
 * l'application.</p>
 *
 * <p><strong>Pourquoi un vrai serveur, et pas un mock.</strong> Ce qui est en jeu
 * ici est le DIALOGUE avec media-service : l'en-tete de jeton, la lecture du
 * champ {@code ownerId}, et surtout le traitement d'un 404. Un mock du client
 * n'eprouverait que le code du test.</p>
 */
class AttachingSomeoneElsesMediaIsRefusedTest {

    private static final UUID MEDIA = UUID.fromString("7b4f5c0e-1d2a-4b3c-8d9e-0f1a2b3c4d5e");
    private static final String OWNER = "auth-4";
    private static final String SOMEONE_ELSE = "auth-55";

    private HttpServer server;
    private MediaOwnershipClient client;
    private volatile String lastToken;

    @BeforeEach
    void startMediaService() throws IOException {
        server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/internal/media/", exchange -> {
            lastToken = exchange.getRequestHeaders().getFirst("X-Internal-Token");
            String path = exchange.getRequestURI().getPath();
            byte[] body;
            int status;
            if (path.contains(MEDIA.toString())) {
                status = 200;
                body = ("{\"id\":\"" + MEDIA + "\",\"ownerId\":\"" + OWNER
                        + "\",\"status\":\"READY\",\"visibility\":\"PUBLIC\",\"mediaType\":\"IMAGE\","
                        + "\"thumbnailStatus\":\"READY\"}").getBytes(StandardCharsets.UTF_8);
            } else {
                status = 404;
                body = "{\"code\":\"MEDIA_NOT_FOUND\"}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new MediaOwnershipClient("http://127.0.0.1:" + server.getAddress().getPort(), "jeton-de-test");
    }

    @AfterEach
    void stopMediaService() {
        server.stop(0);
    }

    @Test
    @DisplayName("le proprietaire peut rattacher son propre media")
    void theownerCanAttachTheirOwnMedia() {
        assertDoesNotThrow(() -> client.requireOwnedMedia(List.of(MEDIA), OWNER));
        assertEquals("jeton-de-test", lastToken, "la route interne exige le jeton de service");
    }

    @Test
    @DisplayName("quelqu'un d'autre reçoit MEDIA_NOT_OWNED")
    void someoneElseGetsMediaNotOwned() {
        ContentException refused = assertThrows(ContentException.class,
                () -> client.requireOwnedMedia(List.of(MEDIA), SOMEONE_ELSE));

        assertEquals("MEDIA_NOT_OWNED", refused.getCode());
    }

    /**
     * Un media INEXISTANT recoit exactement le meme refus.
     *
     * <p>C'est la regle qui compte : repondre « introuvable » pour l'un et
     * « interdit » pour l'autre permettrait d'enumerer les identifiants qui
     * existent, un par requete.</p>
     */
    @Test
    @DisplayName("un media inexistant donne le MEME refus, sans reveler son absence")
    void anabsentMediaGivesTheSameRefusalWithoutRevealingItsAbsence() {
        UUID unknown = UUID.randomUUID();

        ContentException absent = assertThrows(ContentException.class,
                () -> client.requireOwnedMedia(List.of(unknown), OWNER));
        ContentException notOwned = assertThrows(ContentException.class,
                () -> client.requireOwnedMedia(List.of(MEDIA), SOMEONE_ELSE));

        assertEquals(notOwned.getCode(), absent.getCode(), "le meme code");
        assertEquals(notOwned.getMessage(), absent.getMessage(), "et le meme message");
        assertTrue(!absent.getMessage().contains(unknown.toString()),
                "le message ne cite pas l'identifiant demande");
    }

    @Test
    @DisplayName("un lot ou un seul media est etranger est refuse en entier")
    void abatchWithASingleForeignMediaIsRefusedWhole() {
        assertThrows(ContentException.class,
                () -> client.requireOwnedMedia(List.of(MEDIA, UUID.randomUUID()), OWNER));
    }

    @Test
    @DisplayName("une liste vide ou nulle ne declenche aucun appel")
    void anemptyOrNullListTriggersNoCall() {
        lastToken = null;

        assertDoesNotThrow(() -> client.requireOwnedMedia(List.of(), OWNER));
        assertDoesNotThrow(() -> client.requireOwnedMedia(null, OWNER));

        assertEquals(null, lastToken, "aucun appel ne doit partir : il n'y a rien a verifier");
    }

    /**
     * Sans jeton interne, le rattachement est REFUSE, pas laisse passer.
     *
     * <p>Rattacher un media ECRIT quelque chose : contrairement a la lecture d'un
     * commentaire, un doute ne doit pas se resoudre en faveur de l'appelant.</p>
     */
    @Test
    @DisplayName("sans jeton interne, le rattachement est refuse")
    void withoutAnInternalTokenTheAttachmentIsRefused() {
        MediaOwnershipClient withoutToken =
                new MediaOwnershipClient("http://127.0.0.1:" + server.getAddress().getPort(), "");

        ContentException refused = assertThrows(ContentException.class,
                () -> withoutToken.requireOwnedMedia(List.of(MEDIA), OWNER));

        assertEquals("MEDIA_SERVICE_UNAVAILABLE", refused.getCode(),
                "ce n'est pas la faute de l'appelant : 503, et non 403");
    }

    @Test
    @DisplayName("media-service injoignable refuse aussi")
    void anunreachableMediaServiceAlsoRefuses() {
        MediaOwnershipClient unreachable = new MediaOwnershipClient("http://127.0.0.1:1", "jeton-de-test");

        ContentException refused = assertThrows(ContentException.class,
                () -> unreachable.requireOwnedMedia(List.of(MEDIA), OWNER));

        assertEquals("MEDIA_SERVICE_UNAVAILABLE", refused.getCode());
    }

    // ---- Le controle est bien SUR le chemin, pas seulement disponible ----------

    @Test
    @DisplayName("les deux chemins de publication appellent la verification")
    void thetwoPublicationPathsCallTheCheck() throws IOException {
        String posts = read("src/main/java/com/yeyamo_mobile/api/content_service/application/"
                + "PostApplicationService.java");
        assertTrue(posts.contains("requireOwnedMedia(c,authorId)"), "la creation d'un brouillon");
        assertTrue(posts.contains("requireOwnedMedia(c,actorId)"), "et sa mise a jour");

        String stories = read("src/main/java/com/yeyamo_mobile/api/content_service/application/StoryService.java");
        assertTrue(stories.contains("mediaOwnership.requireOwnedMedia(java.util.List.of(mediaId), authorId)"),
                "la creation d'une story");

        String handler = read("src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/"
                + "GlobalExceptionHandler.java");
        assertTrue(handler.contains("\"MEDIA_NOT_OWNED\".equals(e.getCode())?HttpStatus.FORBIDDEN"),
                "le refus doit sortir en 403, et non en 400");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
