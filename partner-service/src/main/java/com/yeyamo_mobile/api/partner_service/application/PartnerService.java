package com.yeyamo_mobile.api.partner_service.application;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.yeyamo_mobile.api.partner_service.application.port.*;
import com.yeyamo_mobile.api.partner_service.domain.model.*;
import com.yeyamo_mobile.api.partner_service.domain.port.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class PartnerService {
    private static final Logger log = LoggerFactory.getLogger(PartnerService.class);
    private static final Set<String> TYPES = Set.of("image/jpeg", "image/png");
    private final PartnerRepository partners;
    private final PartnerDocumentRepository documents;
    private final DocumentStoragePort storage;
    private final PartnerOutboxPort outbox;
    private final DefaultKycPolicy kycPolicy;
    private final long maxSize;

    public PartnerService(PartnerRepository p, PartnerDocumentRepository d, DocumentStoragePort s,
            PartnerOutboxPort o, DefaultKycPolicy policy,
            @org.springframework.beans.factory.annotation.Value("${yeyamo.documents.max-size-bytes:8388608}") long max) {
        partners = p; documents = d; storage = s; outbox = o; kycPolicy = policy; maxSize = max;
    }

    @Transactional
    public Partner create(String owner, String legal, String trade, BusinessType type, String registration,
            String tax, String email, String phone, String website, String description, String correlation) {
        return create(owner, legal, trade, type, registration, tax, email, phone, website, description,
                null, null, correlation);
    }

    @Transactional
    public Partner create(String owner, String legal, String trade, BusinessType type, String registration,
            String tax, String email, String phone, String website, String description, String primaryCountry,
            Set<String> operatingCountries, String correlation) {
        if (partners.existsByOwnerUserId(owner))
            throw error("PARTNER_ALREADY_EXISTS", "Un compte partenaire existe deja", HttpStatus.CONFLICT);
        Partner partner = Partner.create(owner, legal, type, email);
        partner.update(legal, trade, type, registration, tax, email, phone, website, description);
        partner.setPrimaryCountryCode(primaryCountry);
        partner.setOperatingCountries(operatingCountries);
        partner = partners.save(partner);
        event("partner.created", partner, owner, correlation);
        return partner;
    }

    @Transactional(readOnly = true) public Partner me(String owner) { return owned(owner); }
    @Transactional(readOnly = true) public List<PartnerDocument> myDocuments(String owner) { return documents.findByPartnerId(owned(owner).getId()); }
    @Transactional(readOnly = true)
    public Partner publicPartner(UUID id) {
        Partner partner = partners.findById(id).orElseThrow(this::notFound);
        if (!partner.isPublic()) throw error("PARTNER_NOT_ACCESSIBLE", "Partenaire non accessible", HttpStatus.NOT_FOUND);
        return partner;
    }
    @Transactional(readOnly = true) public Page<Partner> search(String q, Pageable pageable) { return partners.searchApproved(q, pageable); }

    @Transactional
    public Partner update(String owner, String legal, String trade, BusinessType type, String registration,
            String tax, String email, String phone, String website, String description, String correlation) {
        return update(owner, legal, trade, type, registration, tax, email, phone, website, description,
                null, null, correlation);
    }

    @Transactional
    public Partner update(String owner, String legal, String trade, BusinessType type, String registration,
            String tax, String email, String phone, String website, String description, String primaryCountry,
            Set<String> operatingCountries, String correlation) {
        Partner partner = owned(owner);
        try {
            partner.update(legal, trade, type, registration, tax, email, phone, website, description);
            if (primaryCountry != null) partner.setPrimaryCountryCode(primaryCountry);
            if (operatingCountries != null) partner.setOperatingCountries(operatingCountries);
        } catch (IllegalStateException exception) { throw state(exception); }
        Partner saved = partners.save(partner);
        event("partner.updated", saved, owner, correlation);
        return saved;
    }

    @Transactional
    public PartnerDocument addDocument(String owner, DocumentType type, IdentityDocumentKind kind, DocumentSide side,
            String filename, String contentType, long size, InputStream stream, String correlation) throws IOException {
        Partner partner = owned(owner);
        if (!partner.canEditDocuments())
            throw error("PARTNER_DOSSIER_LOCKED", "Votre dossier est en cours d'examen et ne peut plus etre modifie",
                    HttpStatus.CONFLICT);
        if (type == DocumentType.OWNER_IDENTITY) {
            if (kind == null)
                throw error("PARTNER_DOCUMENT_KIND_REQUIRED", "Choisissez le type de piece", HttpStatus.BAD_REQUEST);
            if (side == null)
                throw error("PARTNER_DOCUMENT_SIDE_REQUIRED", "La face de la piece est obligatoire",
                        HttpStatus.BAD_REQUEST);
            if (!kind.requiredSides().contains(side))
                throw error("PARTNER_DOCUMENT_SIDE_INVALID",
                        "Cette face ne correspond pas au type de piece choisi", HttpStatus.BAD_REQUEST);
        }
        if (size <= 0 || size > maxSize)
            throw error("PARTNER_DOCUMENT_TOO_LARGE", "Photo trop lourde (8 Mo au maximum)",
                    HttpStatus.PAYLOAD_TOO_LARGE);
        if (!TYPES.contains(contentType))
            throw error("PARTNER_DOCUMENT_TYPE_UNSUPPORTED", "Format non pris en charge. Utilisez une photo JPEG ou PNG",
                    HttpStatus.BAD_REQUEST);
        if (type == DocumentType.OWNER_IDENTITY) {
            discardSupersededIdentity(partner, kind, side);
        }
        String safeName = filename == null || filename.isBlank() ? "document" : filename;
        String key = storage.store(partner.getId().toString(), safeName, contentType, stream);
        PartnerDocument document = documents.save(
                PartnerDocument.create(partner.getId(), type, kind, side, key, safeName, contentType, size));
        event("partner.document_added", partner, owner, correlation);
        return document;
    }

    /**
     * Retire, dans la meme transaction, la face que celle-ci remplace et, si le partenaire
     * change de type de piece, toutes les pieces de l'autre type. A tout moment, les pieces
     * d'identite actives d'un dossier ont donc le meme type.
     */
    private void discardSupersededIdentity(Partner partner, IdentityDocumentKind kind, DocumentSide side)
            throws IOException {
        for (PartnerDocument existing : documents.findByPartnerId(partner.getId())) {
            if (existing.documentType() != DocumentType.OWNER_IDENTITY) continue;
            boolean otherKind = existing.identityKind() != kind;
            boolean sameFace = existing.identityKind() == kind && existing.side() == side;
            if (otherKind || sameFace) {
                documents.delete(existing);
                storage.delete(existing.storageKey());
            }
        }
    }

    @Transactional
    public void removeDocument(String owner, UUID documentId, String correlation) throws IOException {
        Partner partner = owned(owner);
        if (!partner.canEditDocuments()) throw error("PARTNER_DOSSIER_LOCKED", "Votre dossier est en cours d'examen et ne peut plus etre modifie", HttpStatus.CONFLICT);
        PartnerDocument document = documents.findDocumentById(documentId)
                .orElseThrow(() -> error("DOCUMENT_NOT_FOUND", "Document introuvable", HttpStatus.NOT_FOUND));
        if (!document.partnerId().equals(partner.getId())) throw error("DOCUMENT_NOT_FOUND", "Document introuvable", HttpStatus.NOT_FOUND);
        documents.delete(document); storage.delete(document.storageKey()); event("partner.document_removed", partner, owner, correlation);
    }

    @Transactional
    public Partner submit(String owner, String correlation) {
        Partner partner = owned(owner);
        List<PartnerDocument> docs = documents.findByPartnerId(partner.getId());
        kycPolicy.validate(partner, docs);
        try { partner.submit(); } catch (IllegalStateException exception) { throw state(exception); }
        Partner saved = partners.save(partner);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("partnerId", partner.getId()); payload.put("requesterId", owner);
        payload.put("countryCode", partner.getPrimaryCountryCode());
        payload.put("kycDocumentKeys", docs.stream().map(PartnerDocument::storageKey).toList());
        payload.put("kycDocumentTypes", docs.stream().map(d -> d.documentType().name()).toList());
        outbox.append("partner.submitted", partner.getId(), owner, correlation, payload);
        return saved;
    }

    @Transactional
    public Partner applyDecision(UUID id, PartnerStatus decision, String comment, Integer risk, String correlation) {
        Partner partner = partners.findById(id).orElseThrow(this::notFound);
        PartnerStatus previous = partner.getStatus();
        try { partner.review(decision, comment, risk); } catch (IllegalStateException | IllegalArgumentException exception) { throw state(exception); }
        Partner saved = partners.save(partner);
        event("partner." + decision.name().toLowerCase(), saved, "admin-service", correlation);
        statusChanged(saved, previous, comment, "admin-service", correlation);
        return saved;
    }

    /**
     * Suspension : le partenaire ne peut plus rien publier et ses offres sont masquees.
     *
     * <p>CP 3.0, decision de Daryl : le role PARTNER est desormais RETIRE aussi, par
     * auth-service, a la reception du {@code partner.status_changed} emis ci-dessous.
     * Le statut reste la barriere des services metier ; le role suit la meme
     * decision, pour que le jeton ne porte plus un droit que le statut refuse.</p>
     */
    @Transactional
    public Partner suspend(UUID id, String reason, String actor, String correlation) {
        return transition(id, reason, actor, correlation, true);
    }

    /** Reintegration : les offres redeviennent visibles sans republication. */
    @Transactional
    public Partner reinstate(UUID id, String reason, String actor, String correlation) {
        return transition(id, reason, actor, correlation, false);
    }

    private Partner transition(UUID id, String reason, String actor, String correlation, boolean suspending) {
        Partner partner = partners.findById(id).orElseThrow(this::notFound);
        PartnerStatus previous = partner.getStatus();
        try {
            if (suspending) partner.suspend(reason); else partner.reinstate(reason);
        } catch (IllegalStateException exception) {
            throw error("PARTNER_STATUS_TRANSITION_INVALID", exception.getMessage(), HttpStatus.CONFLICT);
        } catch (IllegalArgumentException exception) {
            throw error("PARTNER_STATUS_REASON_REQUIRED", exception.getMessage(), HttpStatus.BAD_REQUEST);
        }
        Partner saved = partners.save(partner);
        event(suspending ? "partner.suspended" : "partner.reinstated", saved, actor, correlation);
        statusChanged(saved, previous, reason, actor, correlation);
        return saved;
    }

    /**
     * La sortie consommee par les autres services : un etat de statut par partenaire, cle
     * {@code partnerId}, donc ordonne par partenaire. Les evenements {@code partner.<decision>}
     * restent l'entree des decisions et la source des notifications.
     */
    private void statusChanged(Partner partner, PartnerStatus previous, String reason, String actor,
            String correlation) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("partnerId", partner.getId());
        payload.put("ownerUserId", partner.getOwnerUserId());
        payload.put("status", partner.getStatus().name());
        payload.put("previousStatus", previous == null ? null : previous.name());
        payload.put("reason", reason);
        payload.put("occurredAt", partner.getStatusChangedAt() == null
                ? java.time.Instant.now().toString() : partner.getStatusChangedAt().toString());
        outbox.append("partner.status_changed", partner.getId(), actor, correlation, payload);
    }

    private Partner owned(String owner) { return partners.findByOwnerUserId(owner).orElseThrow(this::notFound); }
    private PartnerException notFound() { return error("PARTNER_NOT_FOUND", "Partenaire introuvable", HttpStatus.NOT_FOUND); }
    private PartnerException state(Exception exception) { return error("INVALID_PARTNER_STATE", exception.getMessage(), HttpStatus.CONFLICT); }
    private PartnerException error(String code, String message, HttpStatus status) { return new PartnerException(code, message, status); }

    private void event(String type, Partner partner, String actor, String correlation) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("partnerId", partner.getId()); payload.put("ownerUserId", partner.getOwnerUserId());
        payload.put("status", partner.getStatus().name()); payload.put("legalName", partner.getLegalName());
        // T2-D 1.2 : le nom COMMERCIAL, dont user-service derive l'identifiant
        // public du partenaire a l'approbation. Ajout de champ optionnel : un
        // consommateur qui l'ignore se comporte comme avant, et `legalName` reste
        // le repli quand le partenaire n'a pas de nom commercial.
        payload.put("tradeName", partner.getTradeName());
        payload.put("countryCode", partner.getPrimaryCountryCode());
        payload.put("reason", partner.getStatusReason());
        // Le client ouvre l'ecran du dossier depuis la notification.
        payload.put("link", "/partner/profile");
        outbox.append(type, partner.getId(), actor, correlation, payload);
    }
}
