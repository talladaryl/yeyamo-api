package com.yeyamo_mobile.api.auth_service.config;

import java.time.Instant;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.RoleRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * Cree le premier compte {@code SUPER_ADMIN} a partir de trois variables d'environnement.
 *
 * <p>Sans lui, la base {@code yeyamo_auth} d'un deploiement neuf est vide : la page
 * {@code /admin/login} s'affiche normalement et refuse toutes les combinaisons qu'on lui
 * presente, puisqu'il n'y a rien a refuser d'autre. Aucune inscription publique ne donne le
 * role {@code SUPER_ADMIN}, et c'est voulu. Ce composant est donc le seul chemin.</p>
 *
 * <p>Il ne s'active que si {@code yeyamo.bootstrap-admin.enabled} vaut exactement
 * {@code true} (variable {@code YEYAMO_BOOTSTRAP_ADMIN_ENABLED}). Absent ou a toute autre
 * valeur, le bean n'existe pas : rien ne tourne, rien n'est touche.</p>
 *
 * <h2>Il ECRASE le mot de passe d'un compte existant, deliberement</h2>
 *
 * <p>{@link #run} retrouve le compte <strong>par son adresse</strong> et reecrit son
 * empreinte de mot de passe. Tant que le drapeau vaut {@code true}, le mot de passe est
 * donc remis a la valeur de la variable a <strong>chaque</strong> demarrage du service :
 * un redeploiement, un plantage, une mise a jour de l'hote.</p>
 *
 * <p>Ce n'est pas un defaut. C'est la seule reprise en main prevue quand le mot de passe
 * d'administration est perdu : reposer les variables, redemarrer, se reconnecter. Mais la
 * consequence doit etre comprise avant le premier deploiement, d'ou cette note :
 * <strong>un mot de passe change depuis la console ne survit pas au prochain demarrage
 * tant que le drapeau n'est pas repasse a {@code false}</strong>.</p>
 *
 * <p>Marche a suivre complete, avec la verification du journal et l'etape de fermeture :
 * {@code deploy/ADMIN_BOOTSTRAP.md}.</p>
 *
 * <h2>Les autres choix, et leur raison</h2>
 *
 * <ul>
 *   <li><strong>12 caracteres minimum</strong>, verifies avant toute ecriture : un
 *       {@code IllegalStateException} empeche le service de demarrer. Mieux vaut un
 *       conteneur rouge dans Dokploy qu'un compte {@code SUPER_ADMIN} protege par
 *       {@code admin}.</li>
 *   <li><strong>Adresse normalisee</strong> (espaces retires, minuscules) : sinon
 *       {@code Daryl@Yeyamo.com } creerait un second compte au lieu de retrouver le
 *       premier.</li>
 *   <li><strong>{@code emailVerifiedAt} pose</strong> : au premier demarrage,
 *       {@code MAIL_DELIVERY_ENABLED} vaut encore {@code false} dans la plupart des cas.
 *       Attendre un courriel de verification rendrait le compte inutilisable.</li>
 *   <li><strong>Les roles sont ajoutes, jamais retires</strong> : {@code getRoles().add()}.
 *       Un compte deja pourvu d'autres roles les conserve.</li>
 *   <li><strong>{@code @Order(10)}</strong>, apres le {@code RoleSeeder} en
 *       {@code @Order(0)} : les roles doivent exister avant qu'on tente de les attacher. Si
 *       l'un manque malgre tout, le demarrage echoue en <em>nommant</em> le role plutot
 *       qu'en laissant un compte sans droits.</li>
 *   <li><strong>Le mot de passe n'est jamais journalise</strong>, ni en clair ni hache. La
 *       trace laissee nomme l'adresse et rappelle de refermer la porte.</li>
 * </ul>
 */
@Component
@Order(10)
@ConditionalOnProperty(name = "yeyamo.bootstrap-admin.enabled", havingValue = "true")
public class LocalAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalAdminBootstrap.class);

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public LocalAdminBootstrap(
            UserRepository users,
            RoleRepository roles,
            PasswordEncoder passwordEncoder,
            @Value("${yeyamo.bootstrap-admin.email:}") String email,
            @Value("${yeyamo.bootstrap-admin.password:}") String password) {
        this.users = users;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
        this.email = email;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (normalizedEmail.isBlank() || password == null || password.length() < 12) {
            throw new IllegalStateException(
                    "Local admin bootstrap requires an email and a password of at least 12 characters");
        }

        Role userRole = requiredRole(Roles.USER);
        Role superAdminRole = requiredRole(Roles.SUPER_ADMIN);
        // Retrouve par l'adresse normalisee, sinon cree. Le mot de passe d'un compte
        // existant est donc REECRIT a chaque demarrage tant que le drapeau vaut true :
        // voir la note de la javadoc de cette classe et deploy/ADMIN_BOOTSTRAP.md.
        User admin = users.findByEmail(normalizedEmail).orElseGet(User::new);

        admin.setEmail(normalizedEmail);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setStatus(UserStatus.ACTIVE);
        admin.setEmailVerifiedAt(Instant.now());
        admin.getRoles().add(userRole);
        admin.getRoles().add(superAdminRole);
        users.save(admin);

        log.warn("Local SUPER_ADMIN bootstrap applied for {}. Disable it after provisioning.", normalizedEmail);
    }

    private Role requiredRole(Roles code) {
        return roles.findByCode(code)
                .orElseThrow(() -> new IllegalStateException("Required role is missing: " + code));
    }
}
