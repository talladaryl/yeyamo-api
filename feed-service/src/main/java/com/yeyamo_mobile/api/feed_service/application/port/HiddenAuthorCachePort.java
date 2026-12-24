package com.yeyamo_mobile.api.feed_service.application.port;

/**
 * Oublier la liste de comptes masques d'un spectateur (H1.2).
 *
 * <p>Le resolveur garde cette liste cinq minutes par spectateur, pour ne plus
 * appeler user-service a chaque page et pour pouvoir servir la derniere reponse
 * connue quand cet appel echoue. Un blocage pose a l'instant doit pourtant
 * s'appliquer tout de suite, sinon les publications du compte bloque
 * reapparaitraient jusqu'a cinq minutes -- exactement ce que T2-A 2.2 avait
 * ferme.</p>
 *
 * <p>Un port, et non une dependance directe au resolveur : la projection d'un
 * evenement ne doit pas dependre d'un client HTTP. {@link #NO_OP} sert aux
 * tests de projection, qui ne mettent rien en cache.</p>
 */
public interface HiddenAuthorCachePort {
    /** Ne garde plus de liste pour ce compte. */
    void forget(String authUserId);

    /** Pour les contextes sans cache : il n'y a rien a oublier. */
    HiddenAuthorCachePort NO_OP = authUserId -> { };
}
