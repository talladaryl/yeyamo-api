package com.yeyamo_mobile.api.auth_service.event;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.AdminUserProfileProjection;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.AdminUserProfileProjectionRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * Republie une fois l'identite de chaque compte existant, pour que user-service
 * cree le profil social qui lui manque (T2-A 1.4).
 *
 * <p><strong>Le defaut repare.</strong> Le profil social est cree par
 * {@code user.created}, emis une seule fois a l'inscription. Un compte dont cet
 * unique evenement a echoue -- Kafka indisponible, consommateur en erreur,
 * compte cree avant la mise en service de user-service -- n'a PLUS AUCUN moyen
 * d'obtenir son profil. Vu des autres comptes, il devient « Profil
 * indisponible », sans nom et sans photo, alors qu'il fonctionne parfaitement
 * pour son titulaire : c'est exactement le symptome mesure sur les anciens
 * comptes, dont les huit publications resolvaient toutes un auteur nul.</p>
 *
 * <p><strong>Un type d'evenement dedie.</strong> {@code user.identity_backfill},
 * et non un second {@code user.created} : ce dernier est consomme par
 * notification-service (message de bienvenue), referral-service (attribution de
 * parrainage) et analytics-service. Rejouer {@code user.created} pour tous les
 * comptes aurait souhaite la bienvenue a tout le monde, une fois de plus. Le
 * type dedie n'est consomme que par user-service ; les autres consommateurs le
 * laissent passer, comme ils laissent passer tout type qu'ils ne connaissent
 * pas. Le marqueur {@code replay} est pose en plus, comme ceinture et
 * bretelles : notification-service ignore tout evenement qui le porte
 * (CP 3).</p>
 *
 * <p><strong>Rien n'est ecrase.</strong> Cote user-service,
 * {@code createFromIdentityWithLocation} ne cree que ce qui manque et ne
 * complete que les champs vides : un profil deja present, un pays deja choisi,
 * un nom deja modifie ne sont jamais touches. L'e-mail et le telephone ne sont
 * PAS dans la charge utile -- un profil social n'en a pas l'usage, et
 * referral-service, qui exige un e-mail, reste inerte.</p>
 *
 * <p>Idempotent : la ligne de marquage est ecrite dans la meme transaction que
 * les evenements, donc un redemarrage ne republie rien.</p>
 */
@Component
public class UserIdentityBackfill implements ApplicationRunner {
    /** Change d'identifiant si un nouveau rattrapage complet devient necessaire. */
    static final String RUN_ID = "user.identity_backfill.v1";

    private static final Logger log = LoggerFactory.getLogger(UserIdentityBackfill.class);

    private final UserRepository users;
    private final AdminUserProfileProjectionRepository projections;
    private final UserIdentityBackfillRepository marks;
    private final AuthEventOutbox outbox;

    public UserIdentityBackfill(UserRepository users, AdminUserProfileProjectionRepository projections,
            UserIdentityBackfillRepository marks, AuthEventOutbox outbox) {
        this.users = users;
        this.projections = projections;
        this.marks = marks;
        this.outbox = outbox;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        publishOnce();
    }

    @Transactional
    public int publishOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<User> all = users.findAll();
        Map<Long, String> namesByAuthUserId = new LinkedHashMap<>();
        for (AdminUserProfileProjection projection : projections.findAll()) {
            if (projection.getAuthUserId() != null && projection.getDisplayName() != null) {
                namesByAuthUserId.put(projection.getAuthUserId(), projection.getDisplayName());
            }
        }
        int published = 0;
        int skipped = 0;
        for (User user : all) {
            if (!deservesProfile(user)) {
                skipped++;
                continue;
            }
            outbox.identityBackfilled(user,
                    Optional.ofNullable(namesByAuthUserId.get(user.getId())).orElse(null), RUN_ID);
            published++;
        }
        marks.save(new UserIdentityBackfillEntity(RUN_ID, published, Instant.now()));
        log.info("event=USER_IDENTITY_BACKFILL_DONE runId={} accounts={} skipped={}", RUN_ID, published, skipped);
        return published;
    }

    /**
     * Qui recoit un profil social, et qui n'en recoit pas (T2-A 1.4).
     *
     * <p>Deux exclusions, decidees sur les donnees de production : auth 1 est le
     * seul compte sans profil, et c'est precisement le genre de compte qui ne doit
     * pas en avoir.</p>
     *
     * <ul>
     *   <li><strong>Un compte de console.</strong> {@code ADMIN},
     *   {@code SUPER_ADMIN}, {@code MODERATOR}, {@code SUPPORT}, {@code EDITOR} et
     *   {@code COMMERCIAL} travaillent dans yeyamo-admin, pas dans
     *   l'application : leur donner un profil social les ferait apparaitre dans
     *   la recherche de comptes et dans les suggestions d'abonnement.</li>
     *   <li><strong>Un compte qui n'a jamais ouvert de session.</strong> Rien ne
     *   le rattache a l'application mobile, et un profil cree pour lui n'aurait
     *   ni nom choisi ni pays.</li>
     * </ul>
     *
     * <p>Un compte non vivant -- efface, ou en attente de suppression -- est
     * exclu lui aussi : on ne ressuscite pas un compte qui s'en va.</p>
     */
    static boolean deservesProfile(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) return false;
        if (user.getLastLoginAt() == null) return false;
        return user.getRoles().stream()
                .map(Role::getCode)
                .noneMatch(CONSOLE_ROLES::contains);
    }

    /** Les roles qui travaillent dans la console et jamais dans l'application. */
    private static final java.util.Set<Roles> CONSOLE_ROLES = java.util.EnumSet.of(
            Roles.ADMIN, Roles.SUPER_ADMIN, Roles.MODERATOR, Roles.SUPPORT, Roles.EDITOR, Roles.COMMERCIAL);
}
