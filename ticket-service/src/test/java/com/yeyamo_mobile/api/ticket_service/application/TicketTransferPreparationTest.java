package com.yeyamo_mobile.api.ticket_service.application;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketEntity;

/**
 * T2-C 9 — La preparation du transfert, SANS aucune fonctionnalite visible.
 *
 * <p>Ni ecran, ni endpoint public de transfert ou de revente. Cette phase pose le
 * modele -- acheteur distinct du titulaire, version de QR, historique -- pour que
 * les billets emis d'ici la soient transferables sans nouvelle migration.</p>
 *
 * <p><strong>La garantie la plus importante : aucun QR existant n'est
 * invalide.</strong> Les jetons deja emis portent {@code "ver": 1}, et la
 * migration pose exactement {@code 1} sur les billets existants. La comparaison
 * reste donc vraie, et un billet qui n'a jamais change de main continue d'etre
 * accepte.</p>
 */
class TicketTransferPreparationTest {

    /** Avant tout transfert, l'acheteur EST le titulaire. */
    @Test
    void thePurchaserIsTheHolderUntilATransferHappens() {
        TicketEntity ticket = new TicketEntity();
        ticket.setId(UUID.randomUUID());
        ticket.setOwnerUserId("holder-1");

        assertThat(ticket.getPurchaserUserId()).isNull();
        assertThat(ticket.purchaserUserId()).isEqualTo("holder-1");
    }

    /** Apres un transfert simule, les deux divergent, et c'est le but. */
    @Test
    void aTransferMakesThemDiverge() {
        TicketEntity ticket = new TicketEntity();
        ticket.setOwnerUserId("buyer-1");
        ticket.setPurchaserUserId("buyer-1");

        // Le transfert : le titulaire change, l'acheteur ne bouge pas.
        ticket.setOwnerUserId("receiver-1");

        assertThat(ticket.getOwnerUserId()).isEqualTo("receiver-1");
        assertThat(ticket.purchaserUserId()).isEqualTo("buyer-1");
    }

    /** Un billet existant vaut la version 1 : celle des jetons deja emis. */
    @Test
    void anExistingTicketIsVersionOne() {
        TicketEntity legacy = new TicketEntity();
        assertThat(legacy.getQrVersion()).isNull();
        assertThat(legacy.qrVersion()).isEqualTo(1);
    }

    /** Le jeton porte la version du billet, plus une constante. */
    @Test
    void theTokenCarriesTheTicketVersion() {
        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/crypto/QrTokenService.java"));
        assertThat(source).contains(".claim(\"ver\", ticket.qrVersion())");
        assertThat(source).doesNotContain(".claim(\"ver\", 1)");
    }

    /** L'ancien QR est refuse pour la VRAIE raison apres un changement de titulaire. */
    @Test
    void anOldTokenIsRefusedAsTransferredNotAsUnknown() {
        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/crypto/QrTokenService.java"));
        assertThat(source).contains("QrValidationResult.failure(\"REVOKED\", \"Ticket has been transferred\")");
        // Un jeton sans revendication `ver` vaut 1 : les jetons deja emis passent.
        assertThat(source).contains("(tokenVersion == null ? 1 : tokenVersion)");
        // Et la comparaison ne se declenche que si le billet est retrouve.
        assertThat(source).contains("currentVersion != null &&");
    }

    /** Les frais : 5 % par defaut, bornes, et jamais appliques. */
    @Test
    void theFeeIsFivePercentByDefaultAndUnused() {
        TicketTransferProperties defaults = new TicketTransferProperties(null, null);
        assertThat(defaults.feePercent()).isEqualByComparingTo(new BigDecimal("5"));
        assertThat(defaults.transferEnabled()).isFalse();

        assertThatThrownBy(() -> new TicketTransferProperties(true, new BigDecimal("-1")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TicketTransferProperties(true, new BigDecimal("101")))
                .isInstanceOf(IllegalStateException.class);
    }

    /** Aucune route de transfert n'existe : c'est le drapeau ET l'absence de route. */
    @Test
    void noTransferEndpointExistsAtAll() throws java.io.IOException {
        try (var files = Files.walk(Path.of("src/main/java"))) {
            files.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> {
                        String source = read(path);
                        assertThat(source)
                                .as("aucune route de transfert en V1 : " + path)
                                .doesNotContain("/transfers");
                    });
        }
    }

    /** La migration est additive, idempotente, et n'invalide aucun QR. */
    @Test
    void theMigrationIsIdempotentAndInvalidatesNoQr() {
        String migration = read(Path.of("src/main/resources/db/migration/V9__ticket_holder_and_transfers.sql"));
        assertThat(migration).contains("ADD COLUMN IF NOT EXISTS purchaser_user_id");
        assertThat(migration).contains("ADD COLUMN IF NOT EXISTS qr_version");
        assertThat(migration).contains("SET purchaser_user_id = owner_user_id");
        assertThat(migration).contains("SET qr_version = 1");
        assertThat(migration).contains("CREATE TABLE IF NOT EXISTS ticket_transfers");

        String body = migration.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right);
        // Les deux remplissages ne touchent QUE les lignes nulles. Le commentaire
        // de l'en-tete cite « IS NULL » aussi : on ne compte que les instructions.
        assertThat(body.split("IS NULL", -1).length - 1).isEqualTo(2);
        String statements = body.toUpperCase(java.util.Locale.ROOT);
        assertThat(statements).doesNotContain("DELETE");
        assertThat(statements).doesNotContain("TRUNCATE");
        // Aucune table de QR touchee : les credentials existants restent intacts.
        assertThat(statements).doesNotContain("TICKET_QR_CREDENTIALS");
    }

    /** L'historique garde les frais DU MOMENT, pas le parametre courant. */
    @Test
    void theHistoryFreezesTheFeeThatWasApplied() {
        String migration = read(Path.of("src/main/resources/db/migration/V9__ticket_holder_and_transfers.sql"));
        assertThat(migration).contains("fee_percent NUMERIC(5,2)");
        assertThat(migration).contains("fee_amount NUMERIC(15,2)");
        assertThat(migration).contains("qr_version_before INTEGER NOT NULL");
        assertThat(migration).contains("qr_version_after INTEGER NOT NULL");
    }

    /** La note de conception existe, et dit les regles qui comptent. */
    @Test
    void theDesignNoteStatesTheRules() {
        String note = read(Path.of("..").resolve("deploy/design/ticket-transfer.md"));
        assertThat(note).contains("Pas de transfert après le début de l'événement");
        assertThat(note).contains("Pas de transfert d'un billet scanné");
        assertThat(note).contains("même verrou pessimiste");
        assertThat(note).contains("5 %");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
