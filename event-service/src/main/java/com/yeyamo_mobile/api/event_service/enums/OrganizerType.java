package com.yeyamo_mobile.api.event_service.enums;

/**
 * Qui organise. Le meme point d'entree sert aux deux, mais les regles diffèrent :
 * une sortie d'explorateur est publiee tout de suite et exige une capacite, un
 * evenement de partenaire nait en brouillon et se publie par sa propre route.
 */
public enum OrganizerType {
    EXPLORER,
    PARTNER
}
