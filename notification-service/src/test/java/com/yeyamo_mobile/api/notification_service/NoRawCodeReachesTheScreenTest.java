package com.yeyamo_mobile.api.notification_service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.notification_service.domain.UnknownNotificationText;

/**
 * AP 3.1 - Aucun code brut, et aucun identifiant, ne parvient a l'ecran.
 *
 * <p><strong>Le defaut.</strong> {@code JpaTemplateAdapter.render} retombe sur le
 * modele {@code default}, dont le corps est <code>{{message}}</code>, et
 * {@code EventNotificationPolicy.variables} posait
 * {@code message = notificationType}. Tout type sans modele affichait donc son
 * CODE. Dix-neuf types etaient dans ce cas, dont {@code BOOKING_CONFIRMED} et
 * {@code EVENT_REGISTRATION_RECEIVED}, les deux que Daryl a photographies.</p>
 *
 * <p><strong>Pourquoi un test statique.</strong> Les modeles vivent dans des
 * fichiers SQL, pas dans du code : seule une lecture des fichiers peut dire
 * \u00ab il manque un modele pour ce type \u00bb avant le deploiement. Un test sur une base
 * ne verrait que ce qui y est deja.</p>
 *
 * <p>Ce test tombe aussi si quelqu'un AJOUTE un type sans lui donner de modele :
 * c'est tout l'interet de deduire la liste de la source, et non de l'ecrire a la
 * main ici.</p>
 */
class NoRawCodeReachesTheScreenTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");
    private static final Path POLICY = Path.of("src/main/java/com/yeyamo_mobile/api/notification_service"
            + "/infrastructure/messaging/EventNotificationPolicy.java");

    /** Une ligne de modele : identifiant, type, canal, langue, titre, corps. */
    private record Template(String id, String eventType, String channel, String locale,
            String subject, String body) {
    }

    private static final Pattern ROW = Pattern.compile(
            "\\('([0-9a-fA-F-]{36})'\\s*,\\s*'([^']*)'\\s*,\\s*'([^']*)'\\s*,\\s*'([^']*)'\\s*,\\s*"
                    + "((?:'(?:[^']|'')*')|NULL)\\s*,\\s*'((?:[^']|'')*)'");

    /** Un code de machine : majuscules et tirets bas, comme {@code BOOKING_CONFIRMED}. */
    private static final Pattern SCREAMING_SNAKE = Pattern.compile("^[A-Z][A-Z0-9]*(_[A-Z0-9]+)+$");

    /**
     * Les types produits hors du {@code switch} de {@code notificationType}.
     *
     * <p>Ecrits a la main, mais chacun est verifie present dans la source par
     * {@link #everyHardcodedTypeStillExistsInTheSource()} : un renommage casse le
     * test plutot que de le rendre aveugle.</p>
     */
    private static final Set<String> PRODUCED_ELSEWHERE = Set.of(
            "EVENT_CANCELLED", "EVENT_COMPLETED",      // targetedEvent
            "messaging.message.sent",                   // messaging
            "messaging.group.message.sent",             // messaging, variante groupe
            "ARTWORK_ORDER_UPDATED");                   // branche par defaut du switch

    @Test
    @DisplayName("chaque type de notification a un modele dans l'application, en francais")
    void everyNotificationTypeHasAnInAppTemplate() throws IOException {
        Set<String> produced = producedTypes();
        assertTrue(produced.size() >= 40,
                "la lecture de la source n'a trouve que " + produced.size() + " types : "
                        + "le switch a change de forme, ce test ne lit plus rien");

        Map<String, Set<String>> covered = new LinkedHashMap<>();
        for (Template template : templates()) {
            if ("fr".equals(template.locale())) {
                covered.computeIfAbsent(template.eventType(), key -> new LinkedHashSet<>())
                        .add(template.channel());
            }
        }

        List<String> missing = produced.stream()
                .filter(type -> !covered.getOrDefault(type, Set.of()).contains("IN_APP"))
                .sorted()
                .toList();

        assertTrue(missing.isEmpty(),
                "ces types n'ont pas de modele IN_APP en francais et afficheraient donc leur CODE : "
                        + missing);
    }

    @Test
    @DisplayName("chaque type a aussi un modele en anglais")
    void everyNotificationTypeHasAnEnglishTemplate() throws IOException {
        /*
         * Les 24 types qui existaient avant AP 3.1 n'ont encore que du francais :
         * c'est une dette connue, declaree a Daryl, et non un oubli. Ce test ne
         * porte donc que sur les types que V16 introduit, dont il verifie que
         * CHACUN a bien ses deux langues -- sans quoi l'anglais serait a moitie
         * fait des le premier jour.
         */
        Set<String> french = new LinkedHashSet<>();
        Set<String> english = new LinkedHashSet<>();
        for (Template template : templatesOf("V16__human_notification_templates.sql")) {
            if (!"IN_APP".equals(template.channel())) continue;
            // `default` n'est pas un type de notification : c'est le repli, et V16
            // ne lui ajoute QUE l'anglais, le francais existant depuis V1.
            if ("default".equals(template.eventType())) continue;
            (("en".equals(template.locale())) ? english : french).add(template.eventType());
        }
        assertFalse(french.isEmpty(), "V16 est introuvable ou n'insere aucun modele IN_APP");
        assertEquals(french, english,
                "V16 introduit des types sans leur version anglaise");
    }

    @Test
    @DisplayName("aucun titre ni corps de modele n'est un code de machine")
    void noTemplateTextIsAMachineString() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Template template : templates()) {
            for (String value : List.of(template.subject(), template.body())) {
                if (value != null && SCREAMING_SNAKE.matcher(value.trim()).matches()) {
                    problems.add(template.id() + " " + template.eventType() + " : " + value);
                }
            }
        }
        assertTrue(problems.isEmpty(), "des modeles affichent un code brut : " + problems);
    }

    /**
     * Aucun modele ne peut afficher un identifiant.
     *
     * <p>C'est le MEME defaut qu'un code brut, sous une autre forme, et il etait
     * present six fois : {@code Bienvenue {{userId}}}, {@code Le signalement
     * {{reportId}}} deux fois, et {@code {{senderId}}} sur les trois canaux du
     * message prive. V17 les remplace. {@code {{actorName}}} est la variable
     * prevue pour cela depuis CP 8.2 : elle vaut toujours un nom lisible.</p>
     */
    @Test
    @DisplayName("aucun modele n'affiche un identifiant ni le code du type")
    void noTemplateRendersAnIdentifier() throws IOException {
        Set<String> forbidden = Set.of("userId", "senderId", "reportId", "authorId", "followerId",
                "profileId", "postId", "commentId", "bookingId", "eventId", "ticketId",
                "suggestionId", "artworkId", "orderId", "challengeId", "conversationId",
                "notificationType", "eventType");

        // Le texte effectif des modeles, V17 appliquee.
        Map<String, String> bodies = new LinkedHashMap<>();
        for (Template template : templates()) {
            bodies.put(template.id() + "|" + template.eventType(),
                    (template.subject() == null ? "" : template.subject()) + " " + template.body());
        }
        applyUpdatesOf("V17__no_identifier_on_screen.sql", bodies);

        List<String> problems = new ArrayList<>();
        bodies.forEach((key, text) -> {
            for (String variable : forbidden) {
                if (text.contains("{{" + variable + "}}")) {
                    problems.add(key + " affiche {{" + variable + "}}");
                }
            }
        });
        assertTrue(problems.isEmpty(), String.join(" ; ", problems));
    }

    @Test
    @DisplayName("la politique ne pose plus le code du type dans le message")
    void thePolicyNoLongerSeedsTheRawCode() throws IOException {
        String source = Files.readString(POLICY, StandardCharsets.UTF_8);
        assertFalse(source.contains("variables.putIfAbsent(\"message\", notificationType)"),
                "EventNotificationPolicy repose le code brut dans {{message}}");
    }

    @Test
    @DisplayName("un type inconnu rend une phrase, pas un code")
    void anUnknownTypeRendersASentence() {
        assertEquals("Nouvelle activité", UnknownNotificationText.of("fr"));
        assertEquals("Nouvelle activité", UnknownNotificationText.of(null));
        assertEquals("New activity", UnknownNotificationText.of("en"));
        assertFalse(SCREAMING_SNAKE.matcher(UnknownNotificationText.of("fr")).matches());
    }

    @Test
    @DisplayName("les types ecrits a la main dans ce test existent encore dans la source")
    void everyHardcodedTypeStillExistsInTheSource() throws IOException {
        String source = Files.readString(POLICY, StandardCharsets.UTF_8);
        for (String type : PRODUCED_ELSEWHERE) {
            assertTrue(source.contains("\"" + type + "\""),
                    "PRODUCED_ELSEWHERE cite " + type + ", qui n'est plus dans EventNotificationPolicy");
        }
    }

    /* ---------------- lecture de la source et des migrations ---------------- */

    /**
     * Les types que la politique produit, deduits de son {@code switch}.
     *
     * <p>Deux formes : {@code case "a", "b" -> eventType;}, qui rend le type
     * d'evenement tel quel, et {@code case "x" -> "TYPE";}, qui le traduit.</p>
     */
    private static Set<String> producedTypes() throws IOException {
        String source = Files.readString(POLICY, StandardCharsets.UTF_8);
        int start = source.indexOf("private String notificationType(String eventType)");
        int end = source.indexOf("private String recipientFor");
        assertTrue(start > 0 && end > start, "le switch notificationType est introuvable");
        String body = source.substring(start, end);

        Set<String> produced = new LinkedHashSet<>(PRODUCED_ELSEWHERE);
        // Les types traduits : la chaine a droite de la fleche.
        Matcher translated = Pattern.compile("->\\s*\"([A-Za-z_.0-9]+)\"").matcher(body);
        while (translated.find()) {
            produced.add(translated.group(1));
        }
        // Les types rendus tels quels : toutes les chaines avant « -> eventType ».
        int passthrough = body.indexOf("-> eventType;");
        assertTrue(passthrough > 0, "la branche « -> eventType » a disparu");
        Matcher asIs = Pattern.compile("\"([a-z][a-z_.]+)\"").matcher(body.substring(0, passthrough));
        while (asIs.find()) {
            produced.add(asIs.group(1));
        }
        produced.remove("default");
        return produced;
    }

    private static List<Template> templates() throws IOException {
        List<Template> all = new ArrayList<>();
        for (Path script : scripts()) {
            all.addAll(parse(Files.readString(script, StandardCharsets.UTF_8)));
        }
        return all;
    }

    private static List<Template> templatesOf(String fileName) throws IOException {
        Path script = MIGRATIONS.resolve(fileName);
        if (!Files.exists(script)) return List.of();
        return parse(Files.readString(script, StandardCharsets.UTF_8));
    }

    private static List<Template> parse(String sql) {
        List<Template> rows = new ArrayList<>();
        Matcher matcher = ROW.matcher(sql);
        while (matcher.find()) {
            String subject = "NULL".equals(matcher.group(5)) ? null : unquote(matcher.group(5));
            rows.add(new Template(matcher.group(1).toLowerCase(Locale.ROOT), matcher.group(2),
                    matcher.group(3), matcher.group(4), subject, matcher.group(6).replace("''", "'")));
        }
        return rows;
    }

    /**
     * Applique a la main les {@code UPDATE} d'une migration, pour juger le texte
     * EFFECTIF et non celui du premier INSERT.
     */
    private static void applyUpdatesOf(String fileName, Map<String, String> bodies) throws IOException {
        Path script = MIGRATIONS.resolve(fileName);
        if (!Files.exists(script)) return;
        String sql = Files.readString(script, StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile(
                "SET\\s+body_template\\s*=\\s*'((?:[^']|'')*)'\\s*WHERE\\s+id\\s*=\\s*'([0-9a-fA-F-]{36})'",
                Pattern.CASE_INSENSITIVE).matcher(sql);
        while (matcher.find()) {
            String id = matcher.group(2).toLowerCase(Locale.ROOT);
            String replacement = matcher.group(1).replace("''", "'");
            bodies.replaceAll((key, value) -> key.startsWith(id + "|") ? replacement : value);
        }
    }

    private static String unquote(String quoted) {
        return quoted.substring(1, quoted.length() - 1).replace("''", "'");
    }

    private static List<Path> scripts() throws IOException {
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            return files.filter(path -> path.getFileName().toString().matches("V\\d+__.*\\.sql"))
                    .sorted(Comparator.comparingInt(NoRawCodeReachesTheScreenTest::version))
                    .toList();
        }
    }

    private static int version(Path script) {
        Matcher matcher = Pattern.compile("^V(\\d+)__").matcher(script.getFileName().toString());
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }
}
