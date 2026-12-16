package com.yeyamo_mobile.api.moderation_trust_service.domain.model;

/**
 * Types of content that can be reported or moderated
 */
public enum TargetType {
    // Social content
    POST, 
    COMMENT, 
    MEDIA, 
    MESSAGE, 
    STORY,

    /**
     * Un groupe de discussion (C6 0.1).
     *
     * <p>Distinct de {@code MESSAGE}, qui vise un message precis : ici c'est le
     * groupe lui-meme qui est signale, avec son titre et ses membres. La colonne
     * {@code target_type} est un VARCHAR(30) sans contrainte de valeurs, donc
     * cette entree n'exige aucune migration.</p>
     */
    CONVERSATION,
    
    // Actors
    USER, 
    PARTNER, 
    
    // Commerce
    CATALOG_ASSET,
    EVENT,
    PLACE,
    PLACE_SUGGESTION,
    
    // Culture & Artisan content
    ARTWORK,
    ARTISAN,
    CULTURE_CONTENT,
    CULTURE_TRANSLATION,
    LANGUAGE_AUDIO,
    CULTURE_CHALLENGE_SUBMISSION,
    
    // Legal claims
    AUTHENTICITY_CLAIM,
    COPYRIGHT_CLAIM
}
