package com.yeyamo_mobile.api.partner_service.domain.model;
import java.time.Instant;
import java.util.UUID;
public record PartnerDocument(UUID id, UUID partnerId, DocumentType documentType, IdentityDocumentKind identityKind,
 DocumentSide side, String storageKey, String originalFilename, String contentType, long sizeBytes, Instant uploadedAt) {
 public static PartnerDocument create(UUID partnerId, DocumentType type, IdentityDocumentKind kind, DocumentSide side,
   String key, String filename, String contentType, long size) {
  return new PartnerDocument(UUID.randomUUID(), partnerId, type, kind, side, key, filename, contentType, size, Instant.now());
 }
 /** Vrai si cette piece est la piece d'identite du responsable du type et de la face donnes. */
 public boolean isIdentity(IdentityDocumentKind kind, DocumentSide face) {
  return documentType == DocumentType.OWNER_IDENTITY && identityKind == kind && side == face;
 }
}
