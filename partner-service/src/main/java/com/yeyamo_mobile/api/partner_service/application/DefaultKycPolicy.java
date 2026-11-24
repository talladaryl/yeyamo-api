package com.yeyamo_mobile.api.partner_service.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.partner_service.application.port.KycPolicy;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentSide;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentType;
import com.yeyamo_mobile.api.partner_service.domain.model.IdentityDocumentKind;
import com.yeyamo_mobile.api.partner_service.domain.model.Partner;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerDocument;

/**
 * V1 : une seule piece est exigee, pour tous les pays et tous les types de partenaire,
 * la piece d'identite du responsable. Le partenaire choisit entre la carte nationale
 * d'identite (recto et verso) et le passeport (page d'identite).
 */
@Component
public class DefaultKycPolicy implements KycPolicy {
    private final CountryKycRequirementsService requirements;

    public DefaultKycPolicy(CountryKycRequirementsService requirements) {
        this.requirements = requirements;
    }

    @Override
    public void validate(Partner partner, List<PartnerDocument> documents) {
        List<String> missing = missing(partner, documents);
        if (!missing.isEmpty()) {
            throw new PartnerException("PARTNER_DOCUMENTS_MISSING",
                    "Il manque une photo de votre piece d'identite.",
                    HttpStatus.UNPROCESSABLE_ENTITY, Map.of("missing", missing));
        }
    }

    /** Les faces absentes, sous la forme attendue par le client. Vide si le dossier est complet. */
    public List<String> missing(Partner partner, List<PartnerDocument> documents) {
        List<PartnerDocument> identity = documents.stream()
                .filter(document -> document.documentType() == DocumentType.OWNER_IDENTITY)
                .toList();
        if (identity.isEmpty()) {
            return List.of(DocumentType.OWNER_IDENTITY.name());
        }
        IdentityDocumentKind kind = identity.get(0).identityKind();
        if (kind == null) {
            // Piece deposee avant la P2 : le type de piece est inconnu, il faut la redeposer.
            return List.of(DocumentType.OWNER_IDENTITY.name());
        }
        List<DocumentSide> expected = expectedSides(partner, kind);
        List<String> missing = new ArrayList<>();
        for (DocumentSide side : expected) {
            if (identity.stream().noneMatch(document -> document.isIdentity(kind, side))) {
                missing.add(DocumentType.OWNER_IDENTITY.name() + ":" + kind.name() + ":" + side.name());
            }
        }
        return List.copyOf(missing);
    }

    /** Faces exigees, telles que configurees pour ce pays et ce type de partenaire. */
    public List<DocumentSide> expectedSides(Partner partner, IdentityDocumentKind kind) {
        return requirements.acceptedKinds(partner.getPrimaryCountryCode(),
                        partner.getBusinessType() == null ? null : partner.getBusinessType().name())
                .stream()
                .filter(accepted -> accepted.kind() == kind)
                .findFirst()
                .map(CountryKycRequirementsService.AcceptedKind::sides)
                .orElseGet(kind::requiredSides);
    }
}
