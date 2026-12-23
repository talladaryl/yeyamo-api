package com.yeyamo_mobile.api.user_service.application;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;

/**
 * LA regle de blocage. Une seule, pour toutes les surfaces (T2-A 2.2).
 *
 * <p>Avant, chaque surface posait sa propre question a {@code blocks} : l'abonnement
 * appelait {@code existsBlockInEitherDirection}, la recherche et les suggestions
 * lisaient deux listes et les filtraient a la main, le resolveur d'identites ne
 * regardait pas la table du tout, et le profil public non plus. Resultat : un
 * blocage reel refusait l'abonnement mais laissait passer le profil, le fil et la
 * messagerie. La regle vit desormais ici, et nulle part ailleurs.</p>
 *
 * <p><strong>La sourdine n'est pas un blocage.</strong> {@code mutes} est une
 * preference d'affichage : elle retire des contenus du fil de celui qui l'a posee,
 * et ne restreint jamais l'autre compte. Aucune methode de cette classe ne la
 * lit -- c'est volontaire, et un test le verifie.</p>
 *
 * <p><strong>Le blocage est symetrique.</strong> Bloquer, c'est couper le lien dans
 * les deux sens : celui qui bloque ne voit plus l'autre, et l'autre ne le voit plus
 * non plus. Aucune reponse ne dit lequel des deux a bloque -- sauf a celui qui a
 * pose le blocage, qui a le droit de le retirer (T2-A 2.3).</p>
 */
@Component
public class BlockPolicy {
    private final SpringDataBlockRepository blocks;

    public BlockPolicy(SpringDataBlockRepository blocks) {
        this.blocks = blocks;
    }

    /** Vrai si l'un des deux bloque l'autre, dans un sens ou dans l'autre. */
    public boolean blocked(UUID oneProfileId, UUID otherProfileId) {
        if (oneProfileId == null || otherProfileId == null) return false;
        if (oneProfileId.equals(otherProfileId)) return false;
        return blocks.existsBlockInEitherDirection(oneProfileId, otherProfileId);
    }

    /** Vrai si c'est bien ce spectateur qui bloque l'autre : lui peut debloquer. */
    public boolean blockedByViewer(UUID viewerProfileId, UUID otherProfileId) {
        if (viewerProfileId == null || otherProfileId == null) return false;
        return blocks.existsByIdBlockerIdAndIdBlockedId(viewerProfileId, otherProfileId);
    }

    /**
     * Tous les profils masques pour ce spectateur, en DEUX requetes.
     *
     * <p>Pour les lectures par lot -- le fil demande jusqu'a cinquante auteurs
     * d'un coup. Interroger {@link #blocked} par auteur ferait cinquante
     * requetes ; celle-ci en fait deux, quel que soit le lot.</p>
     */
    public Set<UUID> hiddenFor(UUID viewerProfileId) {
        if (viewerProfileId == null) return Set.of();
        List<UUID> blockedByViewer = blocks.findBlockedIds(viewerProfileId);
        List<UUID> blockersOfViewer = blocks.findBlockerIds(viewerProfileId);
        if (blockedByViewer.isEmpty() && blockersOfViewer.isEmpty()) return Set.of();
        Set<UUID> hidden = new LinkedHashSet<>(blockedByViewer);
        hidden.addAll(blockersOfViewer);
        return hidden;
    }
}
