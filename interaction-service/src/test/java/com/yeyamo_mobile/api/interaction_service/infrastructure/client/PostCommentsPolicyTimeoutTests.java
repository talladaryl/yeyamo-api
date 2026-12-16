package com.yeyamo_mobile.api.interaction_service.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;
import com.yeyamo_mobile.api.interaction_service.application.InteractionException;

/**
 * Les delais courts du client de politique des commentaires (C6 0.4).
 *
 * <p>Ce que cela corrige. Le refus prudent de X3 -- 503 quand l'etat des
 * commentaires n'a pas pu etre lu -- n'avait aucun delai propre. Une instance de
 * content-service qui accepte la connexion puis ne repond jamais aurait donc
 * bloque chaque envoi de commentaire jusqu'au delai du systeme, en occupant un
 * fil de requete a chaque fois : la panne du voisin serait devenue la notre.</p>
 *
 * <p>Les deux tests parlent a de VRAIES sockets, sans Mockito : un faux serveur
 * qui accepte et se tait, et un faux serveur qui repond. Ce que l'on verifie
 * n'est pas qu'une methode a ete appelee, mais le TEMPS reellement passe.</p>
 */
class PostCommentsPolicyTimeoutTests {

    private static final UUID POST = UUID.fromString("55555555-5555-4555-8555-555555555555");

    @Test
    @DisplayName("Un serveur qui se tait donne 503 en moins de trois secondes")
    void aStallingContentServiceFailsFast() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            // Les connexions acceptees sont gardees ouvertes et jamais servies :
            // c'est exactement la panne qui faisait durer l'attente.
            List<Socket> held = new ArrayList<>();
            Thread accepting = new Thread(() -> {
                try {
                    while (!Thread.currentThread().isInterrupted()) {
                        held.add(silent.accept());
                    }
                } catch (IOException closed) {
                    // Le socket d'ecoute a ete ferme : fin normale.
                }
            });
            accepting.setDaemon(true);
            accepting.start();

            PostCommentsPolicyClient client = clientFor("http://127.0.0.1:" + silent.getLocalPort());

            long startedAt = System.nanoTime();
            InteractionException refusal = assertThrows(InteractionException.class,
                    () -> client.requireCommentsOpen(POST));
            long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;

            assertEquals("COMMENTS_STATE_UNAVAILABLE", refusal.getCode());
            assertTrue(elapsedMs < 3_000L,
                    () -> "le refus doit arriver en moins de 3 s, reçu après " + elapsedMs + " ms");

            accepting.interrupt();
            for (Socket socket : held) {
                socket.close();
            }
        }
    }

    @Test
    @DisplayName("Aucune relance : le serveur ne voit qu'un seul appel")
    void theClientDoesNotRetry() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/internal/posts", exchange -> {
            calls.incrementAndGet();
            byte[] body = "{\"error\":\"boom\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            PostCommentsPolicyClient client = clientFor("http://127.0.0.1:" + server.getAddress().getPort());

            InteractionException refusal = assertThrows(InteractionException.class,
                    () -> client.requireCommentsOpen(POST));

            assertEquals("COMMENTS_STATE_UNAVAILABLE", refusal.getCode());
            assertEquals(1, calls.get(), "une erreur 500 ne doit pas etre rejouee");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Le chemin normal passe toujours par la fabrique posee ici")
    void theHappyPathStillWorks() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/internal/posts", exchange -> {
            byte[] body = ("{\"postId\":\"" + POST + "\",\"ownerAuthUserId\":\"auth-1\",\"commentsEnabled\":false}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            PostCommentsPolicyClient client = clientFor("http://127.0.0.1:" + server.getAddress().getPort());

            // Les delais courts ne changent pas la regle : commentaires fermes
            // reste un refus distinct de l'indisponibilite.
            InteractionException refusal = assertThrows(InteractionException.class,
                    () -> client.requireCommentsOpen(POST));

            assertEquals("COMMENTS_DISABLED", refusal.getCode());
        } finally {
            server.stop(0);
        }
    }

    /** Le client reel, avec les delais par defaut de C6 0.4 : 1 s et 2 s. */
    private PostCommentsPolicyClient clientFor(String baseUrl) {
        return new PostCommentsPolicyClient(RestClient.builder(), baseUrl, "jeton-interne-de-test", 1_000, 2_000);
    }
}
