package com.yeyamo_mobile.api.booking_service.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * Les noms affichés des participants, éprouvés contre un vrai serveur HTTP.
 *
 * <p>Ce qui compte ici n'est pas qu'un appel soit fait, mais ce qui arrive quand il
 * échoue : la liste doit rester lisible, et <strong>ne jamais</strong> montrer
 * l'identifiant du compte.</p>
 */
class ParticipantIdentityResolverTests {

    private HttpServer server;
    private final List<String> requested = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();
    private int status = 200;

    private static final String AWA = UUID.fromString("11111111-1111-4111-8111-111111111111").toString();
    private static final String BENOIT = UUID.fromString("22222222-2222-4222-8222-222222222222").toString();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/users/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requested.add(path.substring(path.lastIndexOf('/') + 1));
            authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            if (status != 200) {
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
                return;
            }
            String name = path.endsWith(AWA) ? "Awa Mbarga" : "Benoit Essomba";
            byte[] body = ("{\"id\":\"" + path.substring(path.lastIndexOf('/') + 1)
                    + "\",\"displayName\":\"" + name + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private ParticipantIdentityResolver resolver() {
        return new ParticipantIdentityResolver("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @Test
    @DisplayName("Les noms affichés sont lus chez user-service, avec le jeton de l'appelant")
    void displayNamesAreResolved() {
        Map<String, String> names = resolver().displayNames(List.of(AWA, BENOIT), "Bearer jeton-du-partenaire");

        assertThat(names).containsEntry(AWA, "Awa Mbarga").containsEntry(BENOIT, "Benoit Essomba");
        // Le jeton de l'appelant est transmis tel quel : aucune route interne, aucun
        // droit elargi.
        assertThat(authorizations).containsOnly("Bearer jeton-du-partenaire");
    }

    @Test
    @DisplayName("Un identifiant répété n'est lu qu'une fois")
    void duplicatesAreReadOnce() {
        resolver().displayNames(List.of(AWA, AWA, AWA, BENOIT), "Bearer jeton");

        assertThat(requested).containsExactly(AWA, BENOIT);
    }

    @Test
    @DisplayName("Sans réponse de user-service, aucun nom n'est rendu : l'appelant replie")
    void silentUserServiceResolvesNothing() {
        status = 503;

        assertThat(resolver().displayNames(List.of(AWA), "Bearer jeton")).isEmpty();
    }

    @Test
    @DisplayName("Sans jeton, aucune lecture n'est tentée")
    void withoutTokenNothingIsRead() {
        assertThat(resolver().displayNames(List.of(AWA), null)).isEmpty();
        assertThat(requested).isEmpty();
    }

    @Test
    @DisplayName("Le repli nomme la réservation, jamais le compte")
    void fallbackNamesTheBookingNotTheAccount() {
        assertThat(ParticipantIdentityResolver.fallbackName("YY-ABCDEFGHJKLM")).isEqualTo("Client JKLM");
        assertThat(ParticipantIdentityResolver.fallbackName("YY-1")).isEqualTo("Client YY-1");
        assertThat(ParticipantIdentityResolver.fallbackName(null)).isEqualTo("Client");
        assertThat(ParticipantIdentityResolver.fallbackName("  ")).isEqualTo("Client");
        // Le repli ne contient jamais l'identifiant du compte.
        assertThat(ParticipantIdentityResolver.fallbackName("YY-ABCDEFGHJKLM")).doesNotContain(AWA);
    }

    @Test
    @DisplayName("Un identifiant qui n'est pas un UUID ne declenche aucun appel")
    void nonUuidIdentifiersAreSkipped() {
        assertThat(resolver().displayNames(List.of("demo-user"), "Bearer jeton")).isEmpty();
        assertThat(requested).isEmpty();
    }
}
