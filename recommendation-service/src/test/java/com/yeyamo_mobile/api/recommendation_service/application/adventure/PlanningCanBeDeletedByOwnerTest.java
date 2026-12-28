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
 * <p><strong>Ce que faisait le code.</strong> {@code owned()} ne verifiait que
 * l'EXISTENCE du planning : un identifiant suffisait a lire ou supprimer celui
 * d'autrui. Il appelle desormais {@code findDetailByIdAndUserId}, donc la
 * propriete est dans la requete elle-meme.</p>
 *
 * <p><strong>Decision du 27/12 : 404 partout.</strong> Une version intermediaire
 * rendait 403 pour le planning d'un autre compte. La difference entre 403 et 404
 * etait alors un oracle d'existence. La regle retenue est celle de 1.2 sur la
 * propriete des medias : ne jamais reveler l'existence d'une ressource d'autrui.
 * Ce test ne se contente donc pas de verifier deux fois 404 -- il verifie que les
 * deux refus sont INDISCERNABLES : meme statut, meme code, meme message.</p>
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
    @DisplayName("un autre compte recoit 404, et rien n'est supprime")
    void anotherAccountGets404AndNothingIsDeleted() {
        when(plans.findDetailByIdAndUserId(PLAN, SOMEONE_ELSE)).thenReturn(Optional.empty());

        AdventurePlanException refused = assertThrows(AdventurePlanException.class,
                () -> service.delete(SOMEONE_ELSE, PLAN));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("ADVENTURE_PLAN_NOT_FOUND", refused.getCode());
        verify(plans, never()).delete(any());
    }

    @Test
    @DisplayName("un planning inexistant reste un 404")
    void anabsentPlanStaysA404() {
        when(plans.findDetailByIdAndUserId(PLAN, OWNER)).thenReturn(Optional.empty());

        AdventurePlanException absent = assertThrows(AdventurePlanException.class,
                () -> service.delete(OWNER, PLAN));

        assertEquals(HttpStatus.NOT_FOUND, absent.getStatus());
        assertEquals("ADVENTURE_PLAN_NOT_FOUND", absent.getCode());
        verify(plans, never()).delete(any());
    }

    /**
     * Le coeur de la decision du 27/12 : les deux refus sont le MEME refus.
     *
     * <p>Si un jour quelqu'un redonne un statut, un code ou un message particulier
     * au planning d'autrui, c'est ici que cela se voit.</p>
     */
    @Test
    @DisplayName("le refus d'un planning d'autrui est indiscernable d'un planning absent")
    void refusingSomeoneElsesPlanIsIndistinguishableFromAnAbsentPlan() {
        when(plans.findDetailByIdAndUserId(PLAN, SOMEONE_ELSE)).thenReturn(Optional.empty());
        when(plans.findDetailByIdAndUserId(PLAN, OWNER)).thenReturn(Optional.empty());

        AdventurePlanException someoneElses = assertThrows(AdventurePlanException.class,
                () -> service.delete(SOMEONE_ELSE, PLAN));
        AdventurePlanException absent = assertThrows(AdventurePlanException.class,
                () -> service.delete(OWNER, PLAN));

        assertEquals(absent.getStatus(), someoneElses.getStatus());
        assertEquals(absent.getCode(), someoneElses.getCode());
        assertEquals(absent.getMessage(), someoneElses.getMessage());
    }

    /** La meme regle s'applique a la lecture et a l'abandon d'une proposition. */
    @Test
    @DisplayName("la lecture d'un planning d'autrui est refusee de la meme facon")
    void readingSomeoneElsesPlanIsRefusedTheSameWay() {
        when(plans.findDetailByIdAndUserId(eq(PLAN), eq(SOMEONE_ELSE))).thenReturn(Optional.empty());

        AdventurePlanException refused = assertThrows(AdventurePlanException.class,
                () -> service.get(SOMEONE_ELSE, PLAN));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("ADVENTURE_PLAN_NOT_FOUND", refused.getCode());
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
