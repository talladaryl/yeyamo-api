package com.yeyamo_mobile.api.recommendation_service.application.adventure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdventureRecommendationResponse(
        UUID recommendationId, AdventureTargetType targetType, String targetId, Instant scheduledAt,
        List<String> reasonCodes, String title, UUID imageMediaId, String locationLabel,
        Instant startsAt, Instant endsAt, BigDecimal price, String currencyCode,
        AdventureAvailabilityStatus availabilityStatus,
        /**
         * L'identifiant qui OUVRE la fiche de cette proposition (F5.1).
         *
         * <p>Une proposition n'etait pas touchable, et elle ne pouvait pas l'etre :
         * rien ici ne disait quelle fiche ouvrir. Pour un LIEU, {@code targetId}
         * est l'identifiant de l'actif de catalogue, que la fiche d'un lieu
         * n'accepte pas -- elle attend l'identifiant externe.</p>
         *
         * <p>Nul sur une proposition enregistree avant la migration V10 : l'ecran
         * retombe alors sur {@code targetId}, ce qui reste juste pour un
         * evenement, dont les deux identifiants coincident.</p>
         */
        String detailId) {
}
