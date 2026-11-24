package com.yeyamo_mobile.api.ticket_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Validates the production startup order: Flyway creates the empty schema,
 * then Hibernate validates the canonical UUID persistence model.
 *
 * <p><strong>Base dediee.</strong> Le profil de test partage
 * {@code jdbc:h2:mem:ticket_service;DB_CLOSE_DELAY=-1} : une base nommee qui
 * survit a la fermeture de ses connexions. Les autres tests y creent le schema
 * par {@code ddl-auto=create-drop}, Flyway etant desactive pour eux. Ce test
 * trouvait donc un schema deja peuple et echouait sur
 * « Table TICKET_PROCESSED_EVENTS already exists » — un artefact de
 * l'enchainement des tests, <strong>pas</strong> un defaut des migrations :
 * {@code ticket_processed_events} n'est creee qu'une fois, en
 * {@code V2__ticket_reliability.sql:1}. Une base PostgreSQL neuve demarre
 * donc correctement.</p>
 *
 * <p>Changer {@code ddl-auto} dans le profil partage aurait casse tous les
 * autres tests, qui n'ont que lui pour construire leur schema. L'isolation de
 * la base est l'equivalent qui ne casse rien.</p>
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.datasource.url=jdbc:h2:mem:ticket_service_flyway_only;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@ActiveProfiles("test")
class FlywaySchemaValidationTest {

    @Test
    void applicationContextStartsAfterFlywayMigratesTheUuidSchema() {
        // Context startup is the assertion: Flyway and Hibernate must both succeed.
    }
}
