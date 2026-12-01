package com.yeyamo.mobile.api.config_server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Chaque variable obligatoire en production est-elle nommee dans {@code .env.example} ?
 * (R2 lot A, point 10)
 *
 * <p>Le controle existe aussi dans {@code scripts/check-production-env.sh}, mais ce script
 * se lance sur le VPS, au moment du deploiement — donc trop tard pour empecher l'ecart
 * d'exister. Ici, l'ecart casse la construction.</p>
 *
 * <p>Pourquoi ce controle compte : une variable absente du modele est une variable qu'on ne
 * peut pas <em>penser</em> a renseigner. On ne decouvre son absence qu'au moment ou un
 * conteneur refuse de demarrer, ou — pire — ou il demarre et se comporte mal en silence.
 * C'est exactement ce qui est arrive avec {@code ANALYTICS_SERVICE_URL} et
 * {@code CATALOG_SERVICE_URL}, qui retombaient sur {@code localhost} dans un conteneur.</p>
 *
 * <p>Ce test ne lit <strong>jamais</strong> le fichier {@code .env} : il ne travaille que
 * sur {@code .env.example} et {@code deploy/required-env.txt}, qui ne contiennent que des
 * noms. Aucun secret ne passe par ici.</p>
 *
 * <p>Il est place dans config-server parce que c'est le module qui porte la configuration
 * du deploiement ; le sujet n'appartient a aucun service metier.</p>
 */
class RequiredEnvTemplateTest {

    /** Nom de variable eventuellement commente, suivi de `=`. */
    private static final Pattern DECLARATION =
            Pattern.compile("^\\s*#?\\s*([A-Z][A-Z0-9_]*)\\s*=");

    /**
     * Racine du depot, trouvee en remontant depuis le repertoire courant.
     *
     * <p>Maven lance Surefire depuis {@code config-server/}, mais un IDE peut le lancer
     * depuis la racine. On remonte donc jusqu'a trouver les deux fichiers, au lieu de
     * coder un {@code ../} qui ne marcherait que dans un seul cas.</p>
     */
    private static Path repositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        for (int depth = 0; depth < 5 && candidate != null; depth++) {
            if (Files.isRegularFile(candidate.resolve(".env.example"))
                    && Files.isRegularFile(candidate.resolve("deploy/required-env.txt"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        return null;
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** Les noms declares par un modele, commentes ou non. */
    private static Set<String> declaredNames(Path file) {
        Set<String> names = new LinkedHashSet<>();
        for (String line : lines(file)) {
            Matcher matcher = DECLARATION.matcher(line);
            if (matcher.find()) names.add(matcher.group(1));
        }
        return names;
    }

    /** Les noms exiges, lus dans deploy/required-env.txt. */
    private static List<String> requiredNames(Path file) {
        List<String> names = new ArrayList<>();
        for (String raw : lines(file)) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String name = line.split("\\|", 2)[0].strip();
            if (!name.isEmpty()) names.add(name);
        }
        return names;
    }

    @Test
    @DisplayName("Chaque variable de deploy/required-env.txt est nommee dans .env.example")
    void everyRequiredNameIsInTheTemplate() {
        Path root = repositoryRoot();
        if (root == null) {
            // Ni un echec ni un succes silencieux : ce test ne peut rien affirmer sans
            // les deux fichiers, et le dire est plus utile que de passer en vert.
            fail("Racine du depot introuvable : .env.example et deploy/required-env.txt "
                    + "sont attendus a la racine. Repertoire courant : "
                    + Path.of("").toAbsolutePath());
        }

        List<String> required = requiredNames(root.resolve("deploy/required-env.txt"));
        Set<String> declared = declaredNames(root.resolve(".env.example"));

        assertFalse(required.isEmpty(), "deploy/required-env.txt ne nomme aucune variable");

        List<String> absent = required.stream().filter(name -> !declared.contains(name)).toList();
        assertTrue(
                absent.isEmpty(),
                () -> "Ces variables sont obligatoires en production mais absentes de "
                        + ".env.example, donc invisibles pour qui prepare le deploiement :\n  "
                        + String.join("\n  ", absent)
                        + "\nAjoutez-les a .env.example, avec un commentaire d'une ligne et "
                        + "SANS valeur.");
    }

    @Test
    @DisplayName("deploy/required-env.txt ne contient aucune valeur, seulement des noms")
    void theRequiredListCarriesNoValues() {
        Path root = repositoryRoot();
        if (root == null) return; // deja signale par le test precedent

        Path file = root.resolve("deploy/required-env.txt");
        List<String> withValues = lines(file).stream()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                // Un `=` sur une ligne de ce fichier voudrait dire qu'une valeur y a ete
                // ecrite. Le fichier est suivi par Git : ce serait une fuite.
                .filter(line -> line.split("\\|", 2)[0].contains("="))
                .collect(Collectors.toList());

        assertTrue(
                withValues.isEmpty(),
                () -> "deploy/required-env.txt est suivi par Git et ne doit porter que des "
                        + "noms. Ces lignes ressemblent a des valeurs :\n  "
                        + String.join("\n  ", withValues));
    }

    @Test
    @DisplayName("Les trois variables de PAYMENTS, MAIL et BOOKING_QR sont bien exigees")
    void theThreeDecisionsOfV1AreCovered() {
        Path root = repositoryRoot();
        if (root == null) return;

        List<String> required = requiredNames(root.resolve("deploy/required-env.txt"));
        for (String name : List.of("PAYMENTS_ENABLED", "MAIL_DELIVERY_ENABLED",
                "BOOKING_QR_SECRET", "COMPOSE_PROFILES")) {
            assertTrue(
                    required.contains(name),
                    () -> name + " doit figurer dans deploy/required-env.txt : c'est une "
                            + "decision de la V1, pas un detail de configuration.");
        }
    }
}
