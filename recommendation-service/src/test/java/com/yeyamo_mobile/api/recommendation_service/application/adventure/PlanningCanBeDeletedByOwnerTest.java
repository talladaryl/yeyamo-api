package com.yeyamo_mobile.api.recommendation_service.application.adventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.recommendation_service.application.RecommendationQueryService;
import com.yeyamo_mobile.api.recommendation_service.application.port.RecommendationProjectionPort;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanEntity;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanRepository;
import com.yeyamo_mobile.shared.country.CountryConfigClient;

/**
 * AP 2.1 b - Un planning se supprime, et seulement par son proprietaire.
 *
 * <p><strong>Ce que faisait le code, et le compromis assume.</strong>
 * {@code owned()} appelait {@code findDetailByIdAndUserId} et rendait
 * {@code 404 ADVENTURE_PLAN_NOT_FOUND} dans les DEUX cas : planning inexistant, et
 * planning d'un autre compte. C'etait le choix le plus discret -- un 404 ne dit pas
 * qu'un planning existe. La consigne demande 403 pour un autre compte ; en
 * contrepartie, la difference entre 403 et 404 apprend desormais qu'un planning
 * EXISTE. Un identifiant de planning est un UUID v4, donc indevinable : le risque
 * reste theorique, mais il n'etait pas la avant.</p>
 */
class PlanningCanBeDeletedByOwnerTest {

    private static final UUID PLAN = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final String OWNER = "auth-4";
    private static final String SOMEONE_ELSE = "auth-55";

    private final AdventurePlanRepository plans = mock(AdventurePlanRepository.class);
    private final AdventurePlanService service = new AdventurePlanService(plans,
            mock(RecommendationProjectionPort.class), mock(RecommendationQueryService.class),
            mock(CountryConfigClient.class));

    @Test
    @DisplayName("le proprietaire supprime son planning")
    void theownerDeletesTheirPlan() {
        AdventurePlanEntity plan = plan();
        when(plans.findDetailByIdAndUserId(PLAN, OWNER)).thenReturn(Optional.of(plan));

        service.delete(OWNER, PLAN);

        verify(plans).delete(plan);
    }

    @Test
    @DisplayName("un autre compte recoit 403, et rien n'est supprime")
    void anotherAccountGets403AndNothingIsDeleted() {
        when(plans.findDetailByIdAndUserId(PLAN, SOMEONE_ELSE)).thenReturn(Optional.empty());
        when(plans.findOwnerOf(PLAN)).thenReturn(Optional.of(OWNER));

        AdventurePlanException refused = assertThrows(AdventurePlanException.class,
                () -> service.delete(SOMEONE_ELSE, PLAN));

        assertEquals(HttpStatus.FORBIDDEN, refused.getStatus());
        assertEquals("ADVENTURE_PLAN_FORBIDDEN", refused.getCode());
        verify(plans, never()).delete(any());
    }

    @Test
    @DisplayName("un planning inexistant reste un 404")
    void anabsentPlanStaysA404() {
        when(plans.findDetailByIdAndUserId(PLAN, OWNER)).thenReturn(Optional.empty());
        when(plans.findOwnerOf(PLAN)).thenReturn(Optional.empty());

        AdventurePlanException absent = assertThrows(AdventurePlanException.class,
                () -> service.delete(OWNER, PLAN));

        assertEquals(HttpStatus.NOT_FOUND, absent.getStatus());
        assertEquals("ADVENTURE_PLAN_NOT_FOUND", absent.getCode());
        verify(plans, never()).delete(any());
    }

    /** La meme regle s'applique a la lecture et a l'abandon d'une proposition. */
    @Test
    @DisplayName("la lecture d'un planning d'autrui est refusee de la meme facon")
    void readingSomeoneElsesPlanIsRefusedTheSameWay() {
        when(plans.findDetailByIdAndUserId(eq(PLAN), eq(SOMEONE_ELSE))).thenReturn(Optional.empty());
        when(plans.findOwnerOf(PLAN)).thenReturn(Optional.of(OWNER));

        AdventurePlanException refused = assertThrows(AdventurePlanException.class,
                () -> service.get(SOMEONE_ELSE, PLAN));

        assertEquals(HttpStatus.FORBIDDEN, refused.getStatus());
    }

    private static AdventurePlanEntity plan() {
        AdventurePlanEntity plan = new AdventurePlanEntity();
        plan.setId(PLAN);
        plan.setUserId(OWNER);
        plan.setCountryCode("CM");
        plan.setStartDate(LocalDate.of(2026, 12, 26));
        plan.setEndDate(LocalDate.of(2026, 12, 31));
        plan.setCreatedAt(Instant.now());
        plan.setUpdatedAt(Instant.now());
        return plan;
    }
}
