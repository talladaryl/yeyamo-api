package com.yeyamo_mobile.api.catalog_service.application;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.catalog_service.partner.PartnerStatusProjection;
import com.yeyamo_mobile.api.catalog_service.partner.PartnerStatusProjectionRepository;

/**
 * Qui a le droit de changer l'etat d'un actif du catalogue (T2-B 1, STRIDE).
 *
 * <p><strong>Le trou ferme.</strong>
 * {@code PATCH /api/v1/catalog/assets/{id}/status} et
 * {@code DELETE /api/v1/catalog/assets/{id}} ne portaient AUCUN controle : ni
 * {@code @PreAuthorize} sur la route, ni verification de propriete dans
 * {@code CatalogAssetService.changeStatus}. Et le {@code SecurityConfig} du
 * service ouvre {@code /api/v1/catalog/**} au role {@code PARTNER}. N'importe
 * quel partenaire pouvait donc archiver, republier ou supprimer l'actif de
 * N'IMPORTE QUEL autre partenaire -- c'est-a-dire faire disparaitre d'Explorer
 * l'etablissement d'un concurrent, puisque l'index de decouverte suit le statut
 * de l'actif.</p>
 *
 * <p>Le defaut precede T2-B. Il devient critique avec la phase 1 : un
 * etablissement partenaire est desormais publie des sa creation, donc son actif
 * de catalogue porte sa visibilite.</p>
 *
 * <p><strong>La regle.</strong> Un administrateur garde la main sur tout -- c'est
 * le role de la console. Tout autre compte doit etre le PROPRIETAIRE de l'actif :
 * son identifiant d'authentification doit etre celui du partenaire proprietaire,
 * lu dans la projection de statut deja alimentee par Kafka. Un actif sans
 * proprietaire -- importe, ou cree par le catalogue lui-meme -- n'appartient a
 * personne et reste reserve aux administrateurs.</p>
 */
@Component
public class CatalogAssetOwnership {
    private static final Logger log = LoggerFactory.getLogger(CatalogAssetOwnership.class);

    private final PartnerStatusProjectionRepository partners;

    public CatalogAssetOwnership(PartnerStatusProjectionRepository partners) {
        this.partners = partners;
    }

    /** Vrai pour un administrateur de la plateforme. */
    public boolean isAdmin(Authentication authentication) {
        if (authentication == null) return false;
        return authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .anyMatch(authority -> authority.equals("ROLE_ADMIN")
                        || authority.equals("ROLE_SUPER_ADMIN")
                        || authority.equals("ROLE_EDITOR"));
    }

    /**
     * Refuse l'ecriture si ce compte n'est ni administrateur ni proprietaire.
     *
     * @param ownerId le partenaire proprietaire de l'actif, ou {@code null}.
     */
    public void requireAdminOrOwner(Authentication authentication, UUID ownerId) {
        if (isAdmin(authentication)) return;
        if (authentication == null) {
            throw new CatalogException("CATALOG_ASSET_FORBIDDEN", "Cet actif ne vous appartient pas",
                    org.springframework.http.HttpStatus.FORBIDDEN);
        }
        if (ownerId == null) {
            log.warn("event=CATALOG_ASSET_WRITE_DENIED reason=NO_OWNER");
            throw new CatalogException("CATALOG_ASSET_FORBIDDEN", "Cet actif ne vous appartient pas",
                    org.springframework.http.HttpStatus.FORBIDDEN);
        }
        PartnerStatusProjection owner = partners.findById(ownerId).orElse(null);
        if (owner == null || !owner.getOwnerUserId().equals(authentication.getName())) {
            // Ni l'identifiant du compte ni celui du proprietaire ne sont journalises.
            log.warn("event=CATALOG_ASSET_WRITE_DENIED reason=NOT_OWNER");
            throw new CatalogException("CATALOG_ASSET_FORBIDDEN", "Cet actif ne vous appartient pas",
                    org.springframework.http.HttpStatus.FORBIDDEN);
        }
    }
}
