package com.yeyamo_mobile.api.booking_service.application;

import java.math.BigDecimal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ce que l'acheteur doit avancer, une fois la decision V1 appliquee (R2 lot B).
 *
 * <p>La V1 ne prend aucun paiement : une offre {@code ACTIVITY} ou {@code TABLE} se reserve
 * <strong>sans acompte</strong>. Le client reserve, recoit son QR {@code YYB1.}, le
 * partenaire le scanne a l'arrivee. Le delai d'annulation et la tolerance de retard
 * s'appliquent comme avant — ce n'est pas le paiement qui les portait.</p>
 *
 * <h2>Pourquoi ici et non dans l'entite</h2>
 *
 * <p>{@code BookableOfferEntity.amountFor(partySize)} reste inchange : c'est le montant
 * <strong>brut</strong> de l'offre, et le partenaire doit continuer a le voir dans son
 * editeur et son apercu. Une entite JPA n'a de toute facon pas acces a la configuration
 * Spring.</p>
 *
 * <p>Et il y a <strong>deux</strong> sources de montant, pas une : l'offre quand le creneau
 * en a une, le prix unitaire du creneau sinon (les creneaux d'avant P5 n'ont pas d'offre).
 * Mettre la decision dans l'entite n'aurait couvert que la premiere. Ce composant est le
 * seul point que les deux traversent.</p>
 *
 * <h2>Le miroir du mobile</h2>
 *
 * <p>Exactement {@code buyerAmountDue} de
 * {@code yeyamo-mobile-expo58/src/features/payments/payments.ts}. Si les deux divergeaient,
 * le mobile afficherait un acompte que le serveur ne demanderait pas — ou l'inverse, bien
 * plus grave. Le drapeau est le meme des deux cotes : {@code PAYMENTS_ENABLED}.</p>
 */
@Component
public class PaymentsPolicy {

    private final boolean paymentsEnabled;

    public PaymentsPolicy(@Value("${yeyamo.payments.enabled:false}") boolean paymentsEnabled) {
        this.paymentsEnabled = paymentsEnabled;
    }

    /** Les paiements sont-ils ouverts ? Faux en V1. */
    public boolean enabled() {
        return paymentsEnabled;
    }

    /**
     * Le montant reellement du, a partir du montant brut.
     *
     * <p>Zero quand les paiements sont fermes. {@code setScale(2)} parce que tout le reste
     * du service compare des montants a deux decimales ; un {@code BigDecimal.ZERO} nu
     * ferait echouer les egalites strictes.</p>
     */
    public BigDecimal amountDue(BigDecimal gross) {
        if (!paymentsEnabled) {
            return BigDecimal.ZERO.setScale(2);
        }
        return gross == null ? BigDecimal.ZERO.setScale(2) : gross;
    }
}
