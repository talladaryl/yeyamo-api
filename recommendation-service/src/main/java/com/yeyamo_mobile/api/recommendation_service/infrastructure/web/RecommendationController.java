package com.yeyamo_mobile.api.recommendation_service.infrastructure.web;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.recommendation_service.application.*;
import com.yeyamo_mobile.api.recommendation_service.domain.RecommendationContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/v1/recommendations")
public class RecommendationController {

    private final RecommendationQueryService service;

    public RecommendationController(RecommendationQueryService s) { service = s; }

    @GetMapping
    @Operation(summary = "Get personalized recommendations", security = @SecurityRequirement(name = "bearerAuth"))
    public RecommendationPage recommendations(
            Authentication auth,
            @RequestParam(required = false, name = "lat")    Double latitude,
            @RequestParam(required = false, name = "lng")    Double longitude,
            @RequestParam(required = false)                  String languageCodes,
            @RequestParam(required = false, name = "ctx")    String recommendationContext,
            @RequestParam(defaultValue = "0")                int page,
            @RequestParam(defaultValue = "20")               int size,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {

        List<String> langs = languageCodes != null && !languageCodes.isBlank()
                ? Arrays.asList(languageCodes.split(","))
                : List.of();

        try {
            return service.recommend(
                    auth.getName(),
                    new RecommendationContext(latitude, longitude, langs, recommendationContext),
                    page, size, correlation);
        } catch (RuntimeException failure) {
            /*
             * 3b.1 f. JAMAIS de 500 sur cette route : un REPLI.
             *
             * <p>Un rail de recommandations est un agrement, pas une fonction
             * vitale : une page vide se replie proprement cote mobile -- il
             * affiche « les decouvertes du moment » a la place -- alors qu'un 500
             * casse l'ecran d'accueil. Le defaut de fond est corrige
             * (`JpaRecommendationProjectionAdapter.profile` n'avait pas de
             * transaction, et trois collections LAZY y etaient lues hors session),
             * mais la garantie doit tenir meme pour la panne suivante.</p>
             *
             * <p>Le journal porte la CLASSE de l'echec, jamais son message : un
             * message d'exception peut contenir une requete, donc des donnees.</p>
             */
            log.warn("event=RECOMMENDATIONS_DEGRADED page={} size={} reason={}",
                    Math.max(0, page), size, failure.getClass().getSimpleName());
            return new RecommendationPage(Math.max(0, page), Math.max(1, Math.min(50, size)),
                    false, List.of(), java.time.Instant.now());
        }
    }

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(RecommendationController.class);
}
