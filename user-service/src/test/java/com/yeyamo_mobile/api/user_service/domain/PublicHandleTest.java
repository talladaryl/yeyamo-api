package com.yeyamo_mobile.api.user_service.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.user_service.domain.model.PublicHandle;

/**
 * T2-D 1.2 — L'identifiant public derive d'un nom.
 *
 * <p><strong>Ce qui n'existait pas.</strong> Aucun identifiant public cote
 * serveur : le « @… » etait calcule sur le telephone par
 * {@code auth.service.ts:22-25}, avec le repli litteral {@code 'Explorateur'}.
 * D'ou « @explorateur ». Un identifiant calcule localement ne peut etre ni
 * unique, ni stable, ni servir de lien.</p>
 */
class PublicHandleTest {

    /** Le cas nominal : un nom commercial devient un identifiant lisible. */
    @Test
    void aTradeNameBecomesAReadableHandle() {
        assertEquals("cafe-du-port", PublicHandle.from("Café du Port"));
        // L'apostrophe disparait au lieu de separer : les noms commerciaux en
        // contiennent souvent, et couper dessus donne « chez-mama-n-go ».
        assertEquals("chez-mama-ngo", PublicHandle.from("Chez Mama N'Go"));
        assertEquals("loasis-du-nord", PublicHandle.from("L'Oasis du Nord"));
        assertEquals("chez-mama-ngo", PublicHandle.from("Chez Mama N\u2019Go"),
                "l'apostrophe typographique aussi");
        assertEquals("yeyamo-events-237", PublicHandle.from("YeYamo Events 237"));
    }

    /** Les accents disparaissent, jamais le sens. */
    @Test
    void accentsAreFoldedNotDropped() {
        assertEquals("hotel-de-la-reunion", PublicHandle.from("Hôtel de la Réunion"));
        assertEquals("creche-eveil", PublicHandle.from("Crèche Éveil"));
        assertEquals("maison-francaise", PublicHandle.from("Maison Française"));
    }

    /** La ponctuation devient un tiret, sans jamais en laisser deux. */
    @Test
    void punctuationCollapsesToASingleHyphen() {
        assertEquals("bar-resto-le-zen", PublicHandle.from("Bar & Resto -- Le Zen"));
        assertEquals("studio-237", PublicHandle.from("  Studio   237  "));
        assertEquals("a-b-c", PublicHandle.from("A/B/C"));
    }

    /** Jamais de tiret en tete ni en queue. */
    @Test
    void noLeadingOrTrailingHyphen() {
        assertEquals("douala", PublicHandle.from("--Douala--"));
        assertEquals("douala", PublicHandle.from("!!! Douala !!!"));
    }

    /** La longueur est bornee, et la coupe ne laisse pas de tiret pendant. */
    @Test
    void theLengthIsBoundedAndTheCutIsClean() {
        String handle = PublicHandle.from("Le Grand Café du Port de Douala et de ses Environs");
        assertNotNull(handle);
        assertTrue(handle.length() <= PublicHandle.MAX_LENGTH, handle);
        assertFalse(handle.endsWith("-"), handle);

        // Une coupe qui tomberait pile sur un tiret ne doit pas le garder.
        String onHyphen = PublicHandle.from("abcdefghij klmnopqrst uvwxyzabcd efgh");
        assertNotNull(onHyphen);
        assertFalse(onHyphen.endsWith("-"), onHyphen);
    }

    /** Trop court, vide, ou illisible : aucun identifiant, et surtout pas un repli. */
    @Test
    void anUnusableNameYieldsNothing() {
        assertNull(PublicHandle.from(null));
        assertNull(PublicHandle.from("   "));
        assertNull(PublicHandle.from("!!"));
        assertNull(PublicHandle.from("AB"), "deux lettres, c'est sous le minimum");
    }

    /** Les mots reserves sont refuses, y compris ceux de T2-D. */
    @Test
    void reservedWordsAreRefused() {
        assertNull(PublicHandle.from("Explorateur"), "c'est exactement ce que T2-D retire");
        assertNull(PublicHandle.from("Partenaire"));
        assertNull(PublicHandle.from("YeYamo"));
        assertNull(PublicHandle.from("Admin"));
        assertNull(PublicHandle.from("Support"));
        assertTrue(PublicHandle.isReserved("EXPLORATEUR"), "la casse ne contourne pas la reserve");
    }

    /** Un mot reserve en PARTIE d'un nom reste acceptable. */
    @Test
    void aReservedWordInsideALongerNameIsFine() {
        assertEquals("yeyamo-partenaires-sarl", PublicHandle.from("YeYamo Partenaires SARL"));
    }

    /** Le suffixe de collision tient dans la longueur maximale. */
    @Test
    void theCollisionSuffixFitsWithinTheMaximum() {
        String base = PublicHandle.from("Le Grand Café du Port de Douala");
        assertNotNull(base);
        for (int attempt = 2; attempt <= 1000; attempt *= 10) {
            String suffixed = PublicHandle.withSuffix(base, attempt);
            assertTrue(suffixed.length() <= PublicHandle.MAX_LENGTH, suffixed);
            assertTrue(suffixed.endsWith("-" + attempt), suffixed);
            assertTrue(PublicHandle.isValid(suffixed), suffixed);
        }
    }

    /** La validation accepte ce que la derivation produit, et rien de plus. */
    @Test
    void validationMatchesWhatDerivationProduces() {
        assertTrue(PublicHandle.isValid("cafe-du-port"));
        assertTrue(PublicHandle.isValid("studio237"));
        assertFalse(PublicHandle.isValid("Cafe-Du-Port"), "les majuscules sont refusees");
        assertFalse(PublicHandle.isValid("cafe_du_port"), "le tiret bas aussi");
        assertFalse(PublicHandle.isValid("-cafe"), "ni un tiret en tete");
        assertFalse(PublicHandle.isValid("cafe-"), "ni en queue");
        assertFalse(PublicHandle.isValid("cafe--port"), "ni deux tirets");
        assertFalse(PublicHandle.isValid("explorateur"), "ni un mot reserve");
        assertFalse(PublicHandle.isValid("ab"));
        assertFalse(PublicHandle.isValid("a".repeat(31)));
    }

    /** La migration est additive, idempotente, et porte l'unicite sans la casse. */
    @Test
    void theMigrationIsIdempotentAndUniquePerHandle() {
        String migration = read(Path.of("src/main/resources/db/migration/V10__public_handles.sql"));
        assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS public_handle"));
        assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS handle_source"));
        assertTrue(migration.contains("ON user_profiles(LOWER(public_handle))"),
                "l'unicite doit ignorer la casse");
        assertTrue(migration.contains("CREATE TABLE IF NOT EXISTS user_profile_handle_aliases"));

        String statements = migration.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase(java.util.Locale.ROOT);
        assertFalse(statements.contains("DELETE"));
        assertFalse(statements.contains("TRUNCATE"));
        assertFalse(statements.contains("TIMESTAMPTZ"), "H2 ne connait pas ce type");
        assertFalse(statements.contains("INDEX") && statements.contains(" WHERE "),
                "aucun index partiel : H2 ne les connait pas");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
