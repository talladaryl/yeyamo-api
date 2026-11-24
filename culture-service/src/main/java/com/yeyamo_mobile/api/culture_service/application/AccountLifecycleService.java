package com.yeyamo_mobile.api.culture_service.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.culture_service.domain.CultureChallengeSubmission;
import com.yeyamo_mobile.api.culture_service.domain.CultureDeactivatedAuthor;
import com.yeyamo_mobile.api.culture_service.infrastructure.persistence.ChallengeRepositories;
import com.yeyamo_mobile.api.culture_service.infrastructure.persistence.CultureRepositories;

/**
 * Les trois transitions de la suppression de compte, cote culture.
 *
 * <p>Ce service a besoin d'un masquage : {@code GET /culture/challenges/{id}/submissions}
 * rend les contributions ACCEPTED de <em>tous</em> les participants, avec leur
 * identifiant. Une contribution d'un compte en attente de suppression doit en
 * disparaitre, sans etre detruite.</p>
 *
 * <p>A l'effacement :</p>
 * <ul>
 *   <li>les soumissions passent en WITHDRAWN -- le chemin de retrait que le
 *       service connait deja, et que {@code accepted(...)} filtre deja ;</li>
 *   <li>les participations et les tentatives de langue sont supprimees ;</li>
 *   <li>les revisions de recette <strong>en cours</strong> sont supprimees, mais
 *       celles qui ont ete approuvees ou rejetees sont conservees : une recette
 *       publiee descend d'une revision approuvee, et l'effacer effacerait la
 *       provenance d'un contenu que d'autres lisent.</li>
 * </ul>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final ChallengeRepositories.DeactivatedAuthors lifecycles;
    private final ChallengeRepositories.Submissions submissions;
    private final ChallengeRepositories.Participants participants;
    private final CultureRepositories.Attempts attempts;
    private final CultureRepositories.RecipeRevisions revisions;

    public AccountLifecycleService(ChallengeRepositories.DeactivatedAuthors lifecycles,
            ChallengeRepositories.Submissions submissions, ChallengeRepositories.Participants participants,
            CultureRepositories.Attempts attempts, CultureRepositories.RecipeRevisions revisions) {
        this.lifecycles = Objects.requireNonNull(lifecycles, "DeactivatedAuthors est requis");
        this.submissions = submissions;
        this.participants = participants;
        this.attempts = attempts;
        this.revisions = revisions;
    }

    /**
     * Suppression demandee : les contributions de cette personne quittent les
     * listes publiques, sans etre detruites.
     *
     * @return vrai si l'etat a bien ete ecrit
     */
    @Transactional
    public boolean mask(String userId, Instant occurredAt) {
        return apply(userId, occurredAt, true, false);
    }

    /** Suppression annulee : les contributions reviennent telles quelles. */
    @Transactional
    public boolean unmask(String userId, Instant occurredAt) {
        return apply(userId, occurredAt, false, false);
    }

    /**
     * Effacement.
     *
     * @return le nombre de soumissions retirees
     */
    @Transactional
    public int erase(String userId, Instant occurredAt) {
        if (!apply(userId, occurredAt, true, true)) return 0;

        List<CultureChallengeSubmission> owned = submissions.findByUserId(userId);
        int withdrawn = 0;
        for (CultureChallengeSubmission submission : owned) {
            if (submission.getStatus() == CultureChallengeSubmission.Status.WITHDRAWN) continue;
            // Le chemin de retrait existant : accepted(...) ne rend que les
            // soumissions ACCEPTED, donc WITHDRAWN les fait disparaitre.
            submission.withdraw(userId);
            submissions.save(submission);
            withdrawn++;
        }

        int removedParticipations = participants.deleteByUserId(userId);
        int removedAttempts = attempts.deleteByUserId(userId);
        int removedRevisions = revisions.deleteInFlightByAuthor(userId);

        log.info("event=CULTURE_ACCOUNT_ERASED userId={} submissionsWithdrawn={} participations={} "
                + "attempts={} inFlightRevisions={}",
                userId, withdrawn, removedParticipations, removedAttempts, removedRevisions);
        return withdrawn;
    }

    /**
     * Ecrit l'etat de cycle de vie, si cet evenement n'est pas perime.
     *
     * <p>Ceinture par-dessus la bretelle de la cle de partition : un evenement
     * anterieur au dernier applique est ignore, et un compte efface est
     * absorbant.</p>
     */
    private boolean apply(String userId, Instant occurredAt, boolean masked, boolean erased) {
        if (userId == null || userId.isBlank()) return false;
        Optional<CultureDeactivatedAuthor> found = lifecycles.findById(userId);
        if (found.isPresent() && !found.get().accepts(occurredAt)) return false;

        Instant cursor = occurredAt != null ? occurredAt
                : found.map(CultureDeactivatedAuthor::getLastEventAt).orElse(null);
        CultureDeactivatedAuthor row = found
                .orElseGet(() -> new CultureDeactivatedAuthor(userId, masked, erased, cursor));
        row.setMasked(masked);
        row.setErased(erased || found.map(CultureDeactivatedAuthor::isErased).orElse(false));
        row.setLastEventAt(cursor);
        lifecycles.save(row);
        return true;
    }
}
