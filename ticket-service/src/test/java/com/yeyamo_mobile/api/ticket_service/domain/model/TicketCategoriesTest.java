package com.yeyamo_mobile.api.ticket_service.domain.model;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;

/**
 * T2-C 4 - Les categories de billets.
 *
 * <p><strong>Le defaut corrige.</strong> {@code ticket_types} n'avait aucune
 * colonne de categorie : {@code code} et {@code name} etaient du texte libre --
 * la production contient un seul type, de code {@code CONCERT_TIAKOLA}. Rien
 * n'empechait un evenement de porter deux fois la meme categorie, et
 * l'application n'avait aucune etiquette coherente a afficher sur la selection,
 * le billet, « Mes billets » et l'ecran de controle.</p>
 */
class TicketCategoriesTest {

    /** Cinq categories, dans l'ordre du niveau d'entree au plus eleve. */
    @Test
    void fiveCategoriesInOrder() {
        assertEquals(List.of("STANDARD", "CLASSIQUE", "PREMIUM", "VIP", "VVIP"),
                Arrays.stream(TicketCategory.values()).map(Enum::name).toList());
        assertEquals(0, TicketCategory.STANDARD.ordinal(), "STANDARD est le niveau d'entree");
        assertEquals(4, TicketCategory.VVIP.ordinal(), "VVIP le plus eleve");
    }

    /** Un code libre retombe sur STANDARD, comme la migration. */
    @Test
    void anUnknownCodeFallsBackToStandard() {
        assertEquals(TicketCategory.STANDARD, TicketCategory.resolve("CONCERT_TIAKOLA"));
        assertEquals(TicketCategory.STANDARD, TicketCategory.resolve(null));
        assertEquals(TicketCategory.STANDARD, TicketCategory.resolve("  "));
    }

    /** Un code qui nomme une categorie la recoit, casse et espaces compris. */
    @Test
    void aNamingCodeIsRecognised() {
        assertEquals(TicketCategory.VIP, TicketCategory.resolve("vip"));
        assertEquals(TicketCategory.VVIP, TicketCategory.resolve(" VVIP "));
        assertEquals(TicketCategory.PREMIUM, TicketCategory.resolve("Premium"));
    }

    /** Un type d'avant T2-C, sans valeur persistee, est classe pareil. */
    @Test
    void aTypeWithoutAPersistedCategoryIsStillClassified() {
        TicketTypeEntity legacy = new TicketTypeEntity();
        legacy.setCode("CONCERT_TIAKOLA");
        assertNull(legacy.getCategory());
        assertEquals(TicketCategory.STANDARD, legacy.category());

        TicketTypeEntity named = new TicketTypeEntity();
        named.setCode("VIP");
        assertEquals(TicketCategory.VIP, named.category());
    }

    /** La valeur persistee prime sur la deduction par le code. */
    @Test
    void aPersistedCategoryWins() {
        TicketTypeEntity type = new TicketTypeEntity();
        type.setCode("CONCERT_TIAKOLA");
        type.setCategory(TicketCategory.VVIP);
        assertEquals(TicketCategory.VVIP, type.category());
    }

    /** La migration est additive, idempotente, et pose l'unicite. */
    @Test
    void theMigrationIsIdempotentAndEnforcesUniqueness() {
        String migration = read(Path.of("src/main/resources/db/migration/V7__ticket_type_categories.sql"));
        assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS category"));
        assertEquals(2, migration.split("category IS NULL", -1).length - 1);
        assertTrue(migration.contains("'STANDARD', 'CLASSIQUE', 'PREMIUM', 'VIP', 'VVIP'"),
                "la reprise doit reconnaitre les cinq codes");
        assertTrue(migration.contains("CREATE UNIQUE INDEX IF NOT EXISTS uk_ticket_types_configuration_category"));
        assertTrue(migration.contains("ON ticket_types(sale_configuration_id, category)"));

        String statements = migration.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase(java.util.Locale.ROOT);
        assertFalse(statements.contains("DELETE"));
        assertFalse(statements.contains("TRUNCATE"));
    }

    /**
     * La regle du code et celle de la migration disent la meme chose.
     *
     * <p>Si elles divergeaient, un type migre et le meme type relu par
     * {@code category()} seraient classes differemment -- un defaut invisible
     * jusqu'au jour ou une etiquette change toute seule.</p>
     */
    @Test
    void theCodeAndTheMigrationAgree() {
        String migration = read(Path.of("src/main/resources/db/migration/V7__ticket_type_categories.sql"));
        for (TicketCategory category : TicketCategory.values()) {
            assertTrue(migration.contains("'" + category.name() + "'"),
                    category + " doit figurer dans la reprise");
            assertEquals(category, TicketCategory.resolve(category.name()));
        }
        assertTrue(migration.contains("SET category = 'STANDARD'"),
                "le repli de la migration doit etre STANDARD, comme resolve()");
    }

    /** Le prix reste a zero tant que les paiements sont fermes (regle CP 4.1 intacte). */
    @Test
    void aPaidCategoryIsStillRefusedWhilePaymentsAreClosed() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/TicketManagementService.java"));
        assertTrue(service.contains("if(price.signum()>0&&!paymentsEnabled)throw new PaidTicketTypesUnavailableException();"),
                "la regle CP 4.1 ne doit pas avoir bouge");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
