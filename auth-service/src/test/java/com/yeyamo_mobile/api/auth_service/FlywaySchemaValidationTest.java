package com.yeyamo_mobile.api.auth_service;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Les migrations Flyway s'appliquent dans l'ordre sur une base <strong>vide</strong>, et le
 * modele JPA correspond au schema qu'elles produisent (R2-003).
 *
 * <h2>Pourquoi ce test est desactive</h2>
 *
 * <p>Il <strong>echoue sous H2</strong>, et pour une raison qui n'est pas un defaut des
 * migrations : un **index partiel** : `CREATE INDEX IF NOT EXISTS idx_auth_outbox_unpublished ON
 * auth_outbox_events(occurred_at) WHERE published_at IS NULL`
 * (`V1__create_auth_schema.sql:19`). La clause `WHERE` d'un index est propre a
 * PostgreSQL ; H2 ne la parse pas, meme en `MODE=PostgreSQL`.</p>
 *
 * <p>La consigne de R2 est explicite : <strong>ne jamais modifier une migration existante
 * pour faire plaisir a H2</strong>. Le schema livre reste donc intact, et ce fichier
 * documente l'obstacle a l'endroit ou on le chercherait.</p>
 *
 * <p><strong>La preuve se fait ailleurs</strong> : {@code scripts/fresh-stack-rehearsal.ps1}
 * demarre toute la pile sur un <strong>PostgreSQL reel</strong> avec des volumes neufs, puis
 * lit {@code flyway_schema_history} de chaque base. C'est la seule preuve qui vaille, parce
 * que H2 en {@code MODE=PostgreSQL} n'est pas PostgreSQL.</p>
 *
 * <p>Pour le reactiver : retirer {@code @Disabled} et faire tourner le test contre un
 * conteneur PostgreSQL. Cela demanderait Testcontainers, une dependance que R2 n'autorise
 * pas.</p>
 *
 * <p>Pourquoi ce test manquait au depart, et pourquoi il compte quand meme. Les autres tests
 * de ce service construisent leur schema par {@code ddl-auto=create-drop}, Flyway
 * <strong>desactive</strong> : ils passent sans executer une seule migration.</p>
 */
@Disabled("H2 ne parse pas la syntaxe PostgreSQL de ces migrations. La preuve se fait par "
        + "scripts/fresh-stack-rehearsal.ps1, sur un PostgreSQL reel. Voir la javadoc.")
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.datasource.url=jdbc:h2:mem:yeyamo_auth_flyway_only;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.flyway.init-sqls=CREATE DOMAIN IF NOT EXISTS TIMESTAMPTZ AS TIMESTAMP WITH TIME ZONE",
})
class FlywaySchemaValidationTest {

    @Test
    @DisplayName("Le contexte demarre apres que Flyway a applique toutes les versions")
    void applicationContextStartsAfterFlywayMigratesEveryVersion() {
        // Le demarrage du contexte EST l'assertion : Flyway et Hibernate doivent reussir.
    }
}
