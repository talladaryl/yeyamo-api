package com.yeyamo_mobile.api.interaction_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.interaction_service.application.port.CommandReceiptPort;
import com.yeyamo_mobile.api.interaction_service.application.port.InteractionOutboxPort;
import com.yeyamo_mobile.api.interaction_service.domain.model.ReviewTargetType;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringCheckInRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringReviewRepository;

/**
 * C3 M5 : {@code GET /api/v1/reviews/EVENT/{id}/aggregate} pour un événement
 * <strong>sans aucun avis</strong>.
 *
 * <p>Deux causes possibles du 500, toutes deux fermées ici :</p>
 * <ul>
 *   <li>la requête à deux colonnes était déclarée {@code Object[]} nu, une forme
 *       que Spring Data peut lire comme « une ligne de deux colonnes » ou comme
 *       « une colonne qui est un tableau » selon sa version ;</li>
 *   <li>{@code avg()} de zéro ligne vaut {@code null} en SQL, et chaque forme de
 *       ligne incomplète devait être tolérée.</li>
 * </ul>
 *
 * <p>Cause <strong>NON VÉRIFIÉE</strong> faute de journaux serveur : ces tests
 * prouvent que ce chemin ne peut plus produire de 500, pas que c'était celui-là.</p>
 */
class ReviewAggregateTests {

    private final SpringReviewRepository reviews = mock(SpringReviewRepository.class);

    private VerifiedReviewService service() {
        RestClient.Builder builder = mock(RestClient.Builder.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
        return new VerifiedReviewService(reviews, mock(SpringCheckInRepository.class),
                mock(CommandReceiptPort.class), mock(InteractionOutboxPort.class), builder,
                "http://place", "http://booking", "http://event", "token");
    }

    private void respondWith(List<Object[]> rows) {
        when(reviews.aggregateActive(anyString(), any(UUID.class))).thenReturn(rows);
    }

    @Test
    @DisplayName("Aucun avis : count=0 et average=null, jamais une erreur")
    void anEventWithoutReviewsAggregatesToZero() {
        // Ce que PostgreSQL rend vraiment : une ligne, un compte nul, une moyenne nulle.
        respondWith(Arrays.<Object[]>asList(new Object[] { 0L, null }));

        var response = service().aggregate(ReviewTargetType.EVENT, UUID.randomUUID());

        assertEquals(0L, response.count());
        assertNull(response.averageRating(), "Zéro avis n'est pas une note de 0 sur 5");
    }

    @Test
    @DisplayName("Aucune ligne du tout : même réponse, sans exception")
    void noRowAtAllAggregatesToZero() {
        respondWith(List.<Object[]>of());

        var response = service().aggregate(ReviewTargetType.EVENT, UUID.randomUUID());

        assertEquals(0L, response.count());
        assertNull(response.averageRating());
    }

    @Test
    @DisplayName("Une ligne nulle ou tronquée ne jette pas")
    void aTruncatedRowAggregatesToZero() {
        respondWith(Arrays.<Object[]>asList(new Object[] { 3L }));
        var truncated = service().aggregate(ReviewTargetType.EVENT, UUID.randomUUID());
        assertEquals(3L, truncated.count());
        assertNull(truncated.averageRating());

        respondWith(Arrays.<Object[]>asList(new Object[] {}));
        var empty = service().aggregate(ReviewTargetType.EVENT, UUID.randomUUID());
        assertEquals(0L, empty.count());
        assertNull(empty.averageRating());
    }

    @Test
    @DisplayName("Des avis réels sont rendus tels quels")
    void realReviewsAreReported() {
        respondWith(Arrays.<Object[]>asList(new Object[] { 4L, 4.25d }));

        var response = service().aggregate(ReviewTargetType.PLACE, UUID.randomUUID());

        assertEquals(4L, response.count());
        assertEquals(4.25d, response.averageRating());
    }

    @Test
    @DisplayName("Les types numériques de la base sont acceptés indifféremment")
    void anyNumericTypeIsAccepted() {
        // Selon le dialecte, `count()` peut arriver en Integer et `avg()` en BigDecimal.
        respondWith(Arrays.<Object[]>asList(new Object[] { Integer.valueOf(7), new java.math.BigDecimal("3.5") }));

        var response = service().aggregate(ReviewTargetType.EVENT, UUID.randomUUID());

        assertEquals(7L, response.count());
        assertEquals(3.5d, response.averageRating());
    }
}
