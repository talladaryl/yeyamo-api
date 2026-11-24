package com.yeyamo_mobile.api.referral_service.application;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralCodeEntity;
import com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralCodeRepository;
import com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralInvitationRepository;

/**
 * Le parrainage d'un compte supprime.
 *
 * <p><strong>Rien n'est supprime ici, et la base l'interdit.</strong> Trois
 * obstacles, tous verifiables dans {@code V1__referral_schema.sql} :</p>
 * <ul>
 *   <li>{@code referral_history} porte un declencheur
 *       {@code trg_referral_history_immutable} qui leve
 *       {@code 'referral_history is append-only'} sur tout UPDATE ou DELETE :
 *       une suppression ferait echouer toute la transaction d'effacement ;</li>
 *   <li>{@code referral_invitations.code_id} et
 *       {@code referral_attributions.code_id} sont NOT NULL REFERENCES
 *       {@code referral_codes(id)} sans ON DELETE CASCADE : supprimer un code
 *       exigerait de supprimer d'abord des lignes qui appartiennent a
 *       <em>d'autres personnes</em> ;</li>
 *   <li>{@code referral_rewards.beneficiary_user_id} et
 *       {@code referral_attributions.referrer_user_id} sont NOT NULL : ils ne
 *       peuvent pas etre anonymises, et la recompense peut appartenir au
 *       filleul plutot qu'au parrain.</li>
 * </ul>
 *
 * <p>Ce service fait donc les deux seules choses sures : il <strong>desactive
 * les codes</strong> de la personne, pour que plus personne ne puisse s'en
 * servir, et il detache son identifiant des invitations ou la colonne est
 * nullable. Les attributions, les recompenses et l'historique restent, avec
 * l'identifiant seul.</p>
 *
 * <p>Aucun masquage : un code desactive suffit, et rien d'autre n'est expose.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final ReferralCodeRepository codes;
    private final ReferralInvitationRepository invitations;

    public AccountLifecycleService(ReferralCodeRepository codes, ReferralInvitationRepository invitations) {
        this.codes = Objects.requireNonNull(codes, "ReferralCodeRepository est requis");
        this.invitations = invitations;
    }

    /**
     * Desactive les codes et detache les invitations.
     *
     * <p>Rejouable : {@code disable()} sur un code deja desactive ne change
     * rien, et la mise a jour des invitations ne trouve plus de ligne.</p>
     *
     * @return le nombre de codes desactives par cet appel
     */
    @Transactional
    public int erase(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int disabled = 0;
        for (ReferralCodeEntity code : codes.findByOwnerUserId(userId)) {
            code.disable();
            codes.save(code);
            disabled++;
        }
        int detached = invitations.detachInvitedUser(userId);
        log.info("event=REFERRAL_ACCOUNT_CLOSED userId={} codesDisabled={} invitationsDetached={}",
                userId, disabled, detached);
        return disabled;
    }
}
