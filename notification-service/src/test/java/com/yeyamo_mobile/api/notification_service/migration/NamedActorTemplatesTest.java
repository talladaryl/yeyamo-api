package com.yeyamo_mobile.api.notification_service.migration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * CP 8.3 — aucun modele de message n'affiche plus un identifiant.
 *
 * <p>Constat de Daryl : « 52 vous avez recu un message », « 1 vous avez un
 * nouvel abonne ». Les modeles substituaient {@code {{senderId}}},
 * {@code {{userId}}} et {@code {{reportId}}}.</p>
 *
 * <p>Ce test lit TOUTES les migrations de modeles et verifie qu'aucune variable
 * d'identifiant ne subsiste dans un libelle. Il vaut aussi pour les modeles a
 * venir : une migration qui en reintroduirait un ferait echouer cette classe.</p>
 */
class NamedActorTemplatesTest {

    /** Les variables qui portent un identifiant, et non un libelle. */
    private static final List<String> IDENTIFIER_VARIABLES = List.of(
            "senderId", "userId", "reportId", "actorId", "authorId", "followerId",
            "followerAuthUserId", "ownerUserId", "requesterId", "postId", "commentId",
            "conversationId", "messageId", "partnerId", "eventId", "bookingId");

    private static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");

    /** Le type d'evenement de chaque instruction, dans l'ordre des versions. */
    private static List<String[]> statements() throws IOException {
        Pattern insert = Pattern.compile(
                "\\('[0-9a-f-]+',\\s*'([a-zA-Z.*_]+)',\\s*'([A-Z_]+)',\\s*'fr',\\s*'((?:[^']|'')*)',\\s*'((?:[^']|'')*)'\\)");
        Pattern update = Pattern.compile(
                "UPDATE notification_templates[\\s\\S]*?WHERE event_type = '([a-zA-Z._]+)'[\\s\\S]*?;");
        List<String[]> found = new ArrayList<>();
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            List<Path> ordered = files
                    .filter(path -> path.toString().endsWith(".sql"))
                    .sorted(Comparator.comparingInt(NamedActorTemplatesTest::versionOf))
                    .toList();
            for (Path file : ordered) {
                String sql = Files.readString(file, StandardCharsets.UTF_8);
                if (!sql.contains("notification_templates")) continue;
                String code = sql.lines()
                        .filter(line -> !line.stripLeading().startsWith("--"))
                        .reduce("", (left, right) -> left + "\n" + right);
                Matcher inserted = insert.matcher(code);
                while (inserted.find()) {
                    found.add(new String[] { file.getFileName().toString(), "INSERT",
                            inserted.group(1), inserted.group(3) + " " + inserted.group(4) });
                }
                Matcher updated = update.matcher(code);
                while (updated.find()) {
                    found.add(new String[] { file.getFileName().toString(), "UPDATE",
                            updated.group(1), updated.group(0) });
                }
            }
        }
        return found;
    }

    /** Le SQL sans ses commentaires : un commentaire n'est jamais rendu a personne. */
    private static String code(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).lines()
                .filter(line -> !line.stripLeading().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right);
    }

    private static int versionOf(Path file) {
        Matcher version = Pattern.compile("^V(\\d+)__").matcher(file.getFileName().toString());
        return version.find() ? Integer.parseInt(version.group(1)) : Integer.MAX_VALUE;
    }

    @Test
    @DisplayName("Tout libelle qui portait un identifiant est corrige par une migration ulterieure")
    void everyIdentifierWordingIsOverwritten() throws IOException {
        List<String[]> statements = statements();
        List<String> repaired = statements.stream()
                .filter(entry -> "UPDATE".equals(entry[1]))
                .map(entry -> entry[2])
                .toList();

        for (String[] entry : statements) {
            if (!"INSERT".equals(entry[1])) continue;
            boolean carriesAnIdentifier = IDENTIFIER_VARIABLES.stream()
                    .anyMatch(variable -> entry[3].contains("{{" + variable + "}}"));
            boolean anonymous = entry[3].contains("Une personne");
            if (!carriesAnIdentifier && !anonymous) continue;
            assertTrue(repaired.contains(entry[2]),
                    entry[0] + " pose un libelle a corriger pour " + entry[2]
                            + ", et aucune migration ulterieure ne le reecrit : « " + entry[3] + " »");
        }
    }

    @Test
    @DisplayName("Aucune migration posterieure a CP 8.3 ne reintroduit un identifiant")
    void noLaterMigrationBringsBackAnIdentifier() throws IOException {
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            for (Path file : files.filter(path -> versionOf(path) >= 12).toList()) {
                String sql = Files.readString(file, StandardCharsets.UTF_8);
                if (!sql.contains("notification_templates")) continue;
                /*
                 * AP 3.1 : les GARDES sont retirees avant la lecture. Un UPDATE qui
                 * corrige un libelle doit citer son ancien texte dans son WHERE --
                 * « AND body_template = '{{senderId}} : {{bodyPreview}}' » -- pour ne
                 * rien ecraser d'autre. Cette citation n'ECRIT pas l'identifiant,
                 * elle le cherche pour le remplacer : la compter comme une
                 * reintroduction rendait impossible le seul UPDATE sur : V17, qui
                 * precisement supprime {{senderId}}.
                 */
                String code = sql.lines()
                        .filter(line -> !line.stripLeading().startsWith("--"))
                        .reduce("", (left, right) -> left + "\n" + right)
                        .replaceAll("(?i)(WHERE|AND)\\s+body_template\\s*=\\s*'(?:[^']|'')*'", "")
                        .replaceAll("(?i)(WHERE|AND)\\s+subject_template\\s*=\\s*'(?:[^']|'')*'", "");
                for (String variable : IDENTIFIER_VARIABLES) {
                    assertFalse(code.contains("{{" + variable + "}}"),
                            file.getFileName() + " reintroduit {{" + variable + "}}");
                }
            }
        }
    }

    @Test
    @DisplayName("Les formulations demandees sont en place, sujet en tete")
    void theRequestedWordingsArePresent() throws IOException {
        String v12 = code(MIGRATIONS.resolve("V12__named_actors_in_notifications.sql"));

        assertTrue(v12.contains("{{actorName}} vous a envoyé un message"), "message direct");
        assertTrue(v12.contains("{{actorName}} a commencé à vous suivre"), "nouvel abonné");
        assertTrue(v12.contains("{{actorName}} a aimé votre publication"), "mention j'aime");
        assertTrue(v12.contains("{{actorName}} a répondu à votre commentaire"), "réponse");
        assertTrue(v12.contains("{{actorName}} a partagé votre publication"), "partage");
        assertTrue(v12.contains("{{actorName}} a écrit dans {{conversationTitle}}"), "message de groupe");
        // L'objet de l'e-mail nomme aussi la personne.
        assertTrue(v12.contains("Nouveau message de {{actorName}}"), "objet de l'e-mail");
        // Et les identifiants qui servaient de nom ont disparu de ces libelles.
        assertFalse(v12.contains("Bienvenue {{userId}}"), "bienvenue nominative par identifiant");
        assertFalse(v12.contains("{{reportId}}"), "identifiant de signalement");
    }

    @Test
    @DisplayName("Chaque libelle anonyme a recu son remplacant nomme")
    void everyAnonymousWordingHasANamedReplacement() throws IOException {
        String v12 = Files.readString(MIGRATIONS.resolve("V12__named_actors_in_notifications.sql"),
                StandardCharsets.UTF_8);
        // Les quatre evenements dont le libelle disait « Une personne… ».
        for (String eventType : List.of("social.followed", "interaction.like.added",
                "interaction.comment.created", "interaction.post.shared")) {
            assertTrue(v12.contains("event_type = '" + eventType + "'"),
                    "aucun remplacant nomme pour " + eventType);
        }
    }

    @Test
    @DisplayName("La migration CP 8.3 est rejouable")
    void theMigrationIsIdempotent() throws IOException {
        String sql = Files.readString(MIGRATIONS.resolve("V12__named_actors_in_notifications.sql"),
                StandardCharsets.UTF_8);
        assertTrue(sql.contains("ON CONFLICT (id) DO NOTHING"), "l'insertion ignore une ligne déjà posée");
        assertFalse(sql.toUpperCase().contains("DELETE FROM"), "aucune suppression");
        assertFalse(sql.toUpperCase().contains("TRUNCATE"), "aucune troncature");
        // Chaque UPDATE est borné par son type, son canal et sa langue.
        int updates = sql.split("UPDATE notification_templates", -1).length - 1;
        int scoped = sql.split("locale = 'fr'", -1).length - 1;
        assertTrue(scoped >= updates, "chaque UPDATE doit être borné : " + updates + " vs " + scoped);
    }
}
