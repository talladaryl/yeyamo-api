package com.yeyamo_mobile.api.user_service.handle;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataUserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.UserProfileEntity;

/**
 * Donne un identifiant public aux comptes qui n'en ont pas (T2-D 1.2).
 *
 * <p><strong>Ce qui n'existait pas.</strong> Aucun identifiant public cote
 * serveur : le « @… » etait calcule sur le telephone, avec le repli litteral
 * « Explorateur ». Ce rattrapage en pose un, reel et unique, pour chaque compte
 * existant.</p>
 *
 * <p><strong>D'ou vient le nom.</strong> Du nom d'affichage du profil, qui est la
 * seule source dont ce service dispose. Les partenaires approuves recoivent
 * ensuite leur nom COMMERCIAL : {@code PartnerStatusBackfill} de partner-service
 * rejoue {@code partner.status_changed} avec {@code tradeName}, et
 * {@code PartnerStatusConsumer} renomme alors l'identifiant genere en gardant
 * l'ancien en alias. C'est pourquoi l'ordre de demarrage compte -- il est
 * documente dans le rapport.</p>
 *
 * <p><strong>Silencieux.</strong> Aucun evenement n'est emis, donc aucune
 * notification : poser un identifiant n'est pas un fait dont la personne doit
 * etre avertie, et un rattrapage ne doit jamais sonner.</p>
 *
 * <p>Rejouable sans difference : la trace en base court-circuite tout passage
 * suivant, et {@code assignIfMissing} ne touche de toute facon aucun compte qui
 * a deja un identifiant.</p>
 */
@Component
public class PublicHandleBackfill implements ApplicationRunner {
    /** Change d'identifiant si un nouveau rattrapage devient necessaire. */
    static final String RUN_ID = "user.public-handle.v1";

    private static final Logger log = LoggerFactory.getLogger(PublicHandleBackfill.class);

    private final SpringDataUserProfileRepository profiles;
    private final HandleBackfillRepository marks;
    private final PublicHandleService handles;

    public PublicHandleBackfill(SpringDataUserProfileRepository profiles, HandleBackfillRepository marks,
            PublicHandleService handles) {
        this.profiles = profiles;
        this.marks = marks;
        this.handles = handles;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            assignOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : il sera retente.
            log.warn("event=PUBLIC_HANDLE_BACKFILL_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    @Transactional
    public int assignOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<UserProfileEntity> withoutHandle = profiles.findWithoutPublicHandle();
        int assigned = 0;
        for (UserProfileEntity profile : withoutHandle) {
            if (handles.assignIfMissing(profile, profile.getDisplayName()) != null) {
                assigned++;
            }
        }
        marks.save(new HandleBackfillEntity(RUN_ID, assigned, Instant.now()));
        log.info("event=PUBLIC_HANDLE_BACKFILL_DONE runId={} examined={} assigned={}",
                RUN_ID, withoutHandle.size(), assigned);
        return assigned;
    }
}
