package com.yeyamo_mobile.api.partner_service.domain.model;

/** Type de piece d'identite accepte pour {@link DocumentType#OWNER_IDENTITY}. */
public enum IdentityDocumentKind {
    NATIONAL_ID_CARD,
    PASSPORT;

    /** Faces exigees par ce type de piece. */
    public java.util.List<DocumentSide> requiredSides() {
        return this == NATIONAL_ID_CARD
                ? java.util.List.of(DocumentSide.FRONT, DocumentSide.BACK)
                : java.util.List.of(DocumentSide.FRONT);
    }
}
