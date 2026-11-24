package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.partner_service.domain.model.DocumentSide;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentType;
import com.yeyamo_mobile.api.partner_service.domain.model.IdentityDocumentKind;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerDocument;

/**
 * Ce que le partenaire voit de ses propres pieces : jamais le contenu, jamais d'URL,
 * jamais le nom du fichier qu'il a choisi. Le modele ne porte pas de cycle de vie par
 * piece : une piece presente a ete deposee, d'ou le statut unique {@code UPLOADED}.
 */
public record DocumentResponse(UUID id, DocumentType type, IdentityDocumentKind identityKind, DocumentSide side,
        String status, Instant uploadedAt, long sizeBytes, String contentType) {
    public static DocumentResponse from(PartnerDocument document) {
        return new DocumentResponse(document.id(), document.documentType(), document.identityKind(), document.side(),
                "UPLOADED", document.uploadedAt(), document.sizeBytes(), document.contentType());
    }
}
