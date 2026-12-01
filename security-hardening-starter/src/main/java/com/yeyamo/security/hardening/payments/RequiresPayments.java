package com.yeyamo.security.hardening.payments;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Cette route a besoin que les paiements soient ouverts (R2 lot B).
 *
 * <p>Quand {@code yeyamo.payments.enabled} est faux, la route est refusee <strong>avant
 * d'etre executee</strong> : {@code 409 PAYMENTS_DISABLED} pour un encaissement,
 * {@code 422 PAID_TICKETS_DISABLED} pour un billet payant. Rien n'est ecrit en base, aucun
 * evenement n'est emis, aucun appel ne part vers l'agregateur.</p>
 *
 * <h2>Pourquoi une annotation et non un filtre global</h2>
 *
 * <p>Un filtre qui refuserait tout chemin contenant {@code /payment} ou {@code /orders}
 * fermerait aussi la <strong>lecture</strong> : consulter une commande passee, afficher
 * l'historique d'un partenaire, verifier l'etat d'une reservation. Ces parcours n'encaissent
 * rien et doivent rester ouverts — fermer le paiement ne doit pas effacer le passe.</p>
 *
 * <p>Et un filtre se trompe dans l'autre sens aussi : une route d'encaissement dont le
 * chemin ne contient aucun de ces mots passerait a travers. Un motif de chemin est une
 * approximation ; une annotation est une decision, prise route par route, relisible dans le
 * controleur.</p>
 *
 * <p><strong>Une route non annotee n'est jamais refusee</strong>, et c'est tenu par un test
 * du starter ({@code RequiresPaymentsInterceptorTests}). C'est la propriete qui rend ce
 * mecanisme sans danger : son pire defaut possible est d'oublier une route — un paiement
 * passe, ce qui se voit — et non d'en fermer une par surprise.</p>
 *
 * <h2>Ou NE PAS la poser</h2>
 *
 * <p><strong>Pas sur une route dont l'autorisation est verifiee dans le corps de la methode
 * ou par {@code @PreAuthorize}.</strong> L'intercepteur s'execute avant la securite de
 * methode, donc un appelant non autorise recevrait {@code 409 PAYMENTS_DISABLED} la ou il
 * doit recevoir {@code 403}. Un drapeau metier ne doit jamais masquer un refus
 * d'autorisation : cela change un statut que des tests de securite verifient, et cela
 * apprend a un appelant non autorise quelque chose sur l'etat du systeme.</p>
 *
 * <p>Ce n'est pas theorique : {@code AdminPaymentSecurityTest.regularAdminCannotStartReconciliation}
 * est passe de {@code 403} a {@code 409} quand l'annotation a ete posee sur
 * {@code POST /api/v1/payments/admin/reconciliation}. Elle en a ete retiree.</p>
 *
 * <p>Pour ces routes, le refus va <strong>dans la methode, apres le controle
 * d'autorisation</strong> — voir {@code PaymentController.refund} et
 * {@code ArtworkCommerceController.createOffer}. Et quand une route sert a la fois un
 * parcours gratuit et un parcours payant, il va la ou le montant est connu : voir
 * {@code OrderService} de ticket-service, ou l'annotation aurait ferme la billetterie
 * gratuite avec la payante.</p>
 *
 * <h2>Les deux barrieres</h2>
 *
 * <p>Le mobile masque deja ces parcours ({@code EXPO_PUBLIC_PAYMENTS_ENABLED}). Ce garde
 * est la seconde barriere, independante : un mobile plus ancien que le deploiement, ou une
 * variable EAS oubliee, ne doit pas pouvoir declencher un encaissement.</p>
 *
 * <h2>Usage</h2>
 *
 * <pre>{@code
 * @PostMapping("/{id}/refunds")
 * @RequiresPayments            // CASH_IN par defaut
 * public ResponseEntity<Void> refund(@PathVariable UUID id) { ... }
 *
 * @PostMapping("/orders")
 * @RequiresPayments(PaymentFeature.PAID_TICKET)
 * public OrderResponse order(@RequestBody OrderRequest request) { ... }
 * }</pre>
 *
 * <p>Posee sur une classe, elle couvre toutes ses methodes de controleur ; une annotation de
 * methode l'emporte sur celle de la classe.</p>
 */
@Target({ ElementType.METHOD, ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
public @interface RequiresPayments {

    /**
     * Ce que la route demande, et donc comment la refuser.
     *
     * <p>{@link PaymentFeature#CASH_IN} par defaut : c'est le cas le plus courant, et le
     * refus qui laisse un parcours de remplacement.</p>
     */
    PaymentFeature value() default PaymentFeature.CASH_IN;
}
