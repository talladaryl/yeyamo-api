package com.yeyamo_mobile.api.notification_service;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Deux migrations ne doivent jamais inserer la MEME ligne a identifiant fixe.
 *
 * <p><strong>L'incident.</strong> {@code V13__event_staff_notification_templates.sql}
 * reprenait {@code 80000000-0000-0000-0000-000000000001} et {@code -0002}, deja
 * poses par {@code V8__social_follow_notification_templates.sql}. En production,
 * Flyway a echoue en {@code 23505} sur {@code notification_templates_pkey} et
 * notification-service n'a plus demarre du tout. Le
 * {@code ON CONFLICT (event_type, channel, locale)} ne protegeait pas : la cle
 * METIER de ces lignes etait differente de celle de V8, donc le conflit
 * n'arrivait pas sur elle -- il arrivait sur l'identifiant.</p>
 *
 * <p><strong>Pourquoi aucun test ne l'avait vu.</strong> Les tests de migration
 * existants verifient la PORTABILITE (types, index partiels) et le demarrage sur
 * H2, base vide ou chaque migration ne s'applique qu'une fois dans l'ordre :
 * un identifiant reutilise y echoue aussi... mais seulement si la table est
 * atteinte, et {@code FlywaySchemaValidationTest} n'existe que dans
 * ticket-service. notification-service n'avait aucun test de ce genre.</p>
 *
 * <p>Ce test lit les fichiers, sans base : il attrape le doublon AVANT tout
 * deploiement, et pour TOUS les services d'un coup.</p>
 */
class MigrationSeedIdentifiersAreUniqueTest {

    /** Un UUID litteral entre apostrophes dans un script SQL. */
    private static final Pattern UUID_LITERAL = Pattern.compile(
            "'([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})'");

    /**
     * Aucun identifiant fixe n'est insere deux fois, dans aucun service.
     *
     * <p>Le controle porte sur l'ensemble des migrations d'un service : deux
     * fichiers differents qui posent le meme identifiant est exactement
     * l'incident de V13. Un meme fichier qui le repete aussi -- ce serait une
     * faute de copie.</p>
     */
    @Test
    void noFixedIdentifierIsInsertedTwiceInAnyService() throws IOException {
        List<String> problems = new ArrayList<>();

        for (Path migrations : migrationDirectories()) {
            String service = serviceName(migrations);
            Map<String, List<String>> seen = new LinkedHashMap<>();
            for (Path script : scripts(migrations)) {
                String sql = Files.readString(script, StandardCharsets.UTF_8);
                // Seuls les scripts qui INSERENT peuvent poser un identifiant.
                if (!sql.toUpperCase(Locale.ROOT).contains("INSERT INTO")) {
                    continue;
                }
                Matcher matcher = UUID_LITERAL.matcher(sql);
                while (matcher.find()) {
                    seen.computeIfAbsent(matcher.group(1).toLowerCase(Locale.ROOT), key -> new ArrayList<>())
                            .add(script.getFileName().toString());
                }
            }
            seen.forEach((identifier, files) -> {
                if (files.size() > 1) {
                    problems.add(service + " : " + identifier + " insere par " + files);
                }
            });
        }

        assertTrue(problems.isEmpty(), "identifiants fixes en double :\n" + String.join("\n", problems));
    }

    /**
     * Aucune cle metier de {@code notification_templates} n'est posee deux fois.
     *
     * <p>La cle reelle de la table est
     * {@code uk_notification_template UNIQUE(event_type, channel, locale)}
     * ({@code V1:21}). Deux migrations qui posent la meme cle ne cassent pas le
     * demarrage -- le {@code ON CONFLICT} absorbe -- mais la seconde est alors du
     * code mort, et personne ne sait laquelle des deux fait foi.</p>
     */
    @Test
    void noNotificationTemplateBusinessKeyIsSeededTwice() throws IOException {
        Pattern row = Pattern.compile(
                "'[0-9a-fA-F-]{36}'\\s*,\\s*'([^']+)'\\s*,\\s*'([A-Z_]+)'\\s*,\\s*'([a-z]{2})'");
        Map<String, List<String>> seen = new LinkedHashMap<>();

        for (Path script : scripts(Path.of("src/main/resources/db/migration"))) {
            String sql = Files.readString(script, StandardCharsets.UTF_8);
            if (!sql.contains("notification_templates")) {
                continue;
            }
            Matcher matcher = row.matcher(sql);
            while (matcher.find()) {
                String key = matcher.group(1) + "|" + matcher.group(2) + "|" + matcher.group(3);
                seen.computeIfAbsent(key, k -> new ArrayList<>()).add(script.getFileName().toString());
            }
        }

        List<String> duplicates = seen.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> entry.getKey() + " pose par " + entry.getValue())
                .toList();
        assertTrue(duplicates.isEmpty(), "cles metier en double :\n" + String.join("\n", duplicates));
    }

    /**
     * Un {@code ON CONFLICT} sur {@code notification_templates} vise la cle METIER.
     *
     * <p>La cle reelle est {@code uk_notification_template UNIQUE(event_type,
     * channel, locale)} ({@code V1:21}). Viser l'identifiant a la place laisse
     * passer le vrai conflit : deux lignes de meme type, canal et langue
     * echoueraient quand meme.</p>
     *
     * <p><strong>Exemption nommee.</strong> {@code V12__named_actors_in_notifications.sql}
     * vise {@code (id)} et porte ce defaut, mais il est DEJA APPLIQUE en
     * production : sa somme de controle est enregistree, et le modifier ferait
     * echouer Flyway au demarrage. Il est donc exclu, explicitement et avec sa
     * raison, plutot que de faire echouer un test sur un fichier immuable -- un
     * test qu'on ne peut pas satisfaire finit desactive.</p>
     */
    @Test
    void everyConflictClauseTargetsTheRealBusinessKey() throws IOException {
        for (Path script : scripts(Path.of("src/main/resources/db/migration"))) {
            String name = script.getFileName().toString();
            if (name.startsWith("V12__named_actors_in_notifications")) {
                continue;
            }
            String sql = Files.readString(script, StandardCharsets.UTF_8);
            if (!sql.contains("notification_templates") || !sql.contains("ON CONFLICT")) {
                continue;
            }
            // Les espaces varient d'un script a l'autre : on compare sans eux.
            String compact = sql.replaceAll("\\s+", "");
            /*
             * AP 3.1 : la forme NUE « ON CONFLICT DO NOTHING », sans cible, est
             * acceptee -- et elle est meme strictement plus sure que la cle metier.
             * PostgreSQL la fait porter sur TOUTE contrainte d'unicite : la cle
             * metier (event_type, channel, locale) ET la cle primaire (id). C'est
             * exactement ce qui manquait a V13, dont le « ON CONFLICT
             * (event_type, channel, locale) » n'a pas protege contre un UUID deja
             * pris : le conflit arrivait sur l'identifiant, pas sur la cle visee, et
             * notification-service n'a plus demarre. Viser l'identifiant SEUL reste
             * refuse, pour la raison d'origine.
             */
            boolean bare = compact.contains("ONCONFLICTDONOTHING");
            assertTrue(bare || compact.contains("ONCONFLICT(event_type,channel,locale)"),
                    name + " : la cible du ON CONFLICT doit etre la cle metier reelle,"
                            + " ou aucune cible du tout");
        }
    }

    /** Les repertoires de migration de tous les services du depot. */
    private List<Path> migrationDirectories() throws IOException {
        Path root = Path.of("..");
        try (Stream<Path> paths = Files.walk(root, 6)) {
            return paths
                    .filter(Files::isDirectory)
                    .filter(path -> path.endsWith(Path.of("src/main/resources/db/migration")))
                    .filter(path -> !path.toString().contains("target"))
                    .sorted()
                    .toList();
        }
    }

    private List<Path> scripts(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(directory)) {
            return paths
                    .filter(path -> path.getFileName().toString().endsWith(".sql"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
    }

    private String serviceName(Path migrations) {
        // ../<service>/src/main/resources/db/migration
        return migrations.getNameCount() >= 7 ? migrations.getName(1).toString() : migrations.toString();
    }
}
