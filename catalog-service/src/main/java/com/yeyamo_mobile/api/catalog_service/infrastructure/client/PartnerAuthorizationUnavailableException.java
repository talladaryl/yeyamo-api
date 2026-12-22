package com.yeyamo_mobile.api.catalog_service.infrastructure.client;

/**
 * Le service des partenaires n'a pas pu etre interroge (CP 6.3).
 *
 * <p>A distinguer d'un refus : un refus dit « cet artisan n'est pas le votre »,
 * celui-ci dit « nous n'avons pas pu le verifier ». Le premier est definitif, le
 * second invite a reessayer -- et l'application ne peut le dire que si les deux
 * portent un code different.</p>
 *
 * <p>Sous-classe de {@link SecurityException} a dessein : tout
 * {@code catch (SecurityException)} deja ecrit continue de la rattraper, donc
 * aucune ecriture ne passe a l'aveugle pendant l'indisponibilite.</p>
 */
public class PartnerAuthorizationUnavailableException extends SecurityException {
    public PartnerAuthorizationUnavailableException(String message) {
        super(message);
    }
}
