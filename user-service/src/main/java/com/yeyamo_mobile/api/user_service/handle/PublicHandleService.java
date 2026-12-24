package com.yeyamo_mobile.api.user_service.handle;

import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.user_service.domain.model.PublicHandle;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataUserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.UserProfileEntity;

/**
 * Attribue et remplace l'identifiant public d'un compte (T2-D 1.2).
 *
 * <p>La regle d'ECRITURE vit dans {@link PublicHandle}, qui ne connait ni la base
 * ni les collisions. Cette classe-ci ajoute ce qui demande la base : le suffixe
 * numerique quand le candidat est deja pris, la conservation de l'ancien
 * identifiant en alias, et le refus de reecrire un identifiant CHOISI.</p>
 *
 * <p><strong>Ce qui n'est jamais fait.</strong> Un identifiant choisi
 * explicitement n'est pas remplace -- l'approbation d'un partenaire ne touche
 * qu'un identifiant {@code GENERATED}. Et un alias n'est jamais reattribue : le
 * candidat est refuse s'il est deja un alias, meme libre cote profils.</p>
 */
@Service
public class PublicHandleService {

    private static final Logger log = LoggerFactory.getLogger(PublicHandleService.class);

    /** Au-dela, on renonce au nom et on retombe sur un identifiant neutre. */
    private static final int MAX_ATTEMPTS = 50;

    private final SpringDataUserProfileRepository profiles;
    private final HandleAliasRepository aliases;

    public PublicHandleService(SpringDataUserProfileRepository profiles, HandleAliasRepository aliases) {
        this.profiles = profiles;
        this.aliases = aliases;
    }

    /**
     * Le profil que designe cet identifiant, alias compris (T2-D 1.2).
     *
     * <p>L'identifiant courant d'abord, puis les alias : un lien vers un ancien
     * identifiant mene au profil, ce qui EST la redirection demandee. Le client
     * lit l'identifiant courant dans la reponse et peut corriger son adresse.</p>
     */
    @Transactional(readOnly = true)
    public Optional<UserProfileEntity> resolve(String handle) {
        if (handle == null || handle.isBlank()) {
            return Optional.empty();
        }
        String normalized = handle.trim().toLowerCase(java.util.Locale.ROOT);
        Optional<UserProfileEntity> current = profiles.findByPublicHandle(normalized);
        if (current.isPresent()) {
            return current;
        }
        return aliases.findById(normalized)
                .flatMap(alias -> profiles.findByAuthUserId(alias.getAuthUserId()));
    }

    /**
     * Donne un identifiant a un compte qui n'en a pas encore.
     *
     * <p>Ne touche jamais un compte qui en a deja un : c'est ce qui rend le
     * rattrapage rejouable sans difference.</p>
     *
     * @param preferredName le nom dont deriver l'identifiant
     * @return l'identifiant pose, ou {@code null} si le compte en avait deja un
     */
    @Transactional
    public String assignIfMissing(UserProfileEntity profile, String preferredName) {
        if (profile.getPublicHandle() != null) {
            return null;
        }
        String handle = available(PublicHandle.from(preferredName), profile.getAuthUserId());
        profile.setPublicHandle(handle);
        profile.setHandleSource("GENERATED");
        profiles.save(profile);
        log.info("event=PUBLIC_HANDLE_ASSIGNED authUserId={} source=GENERATED", profile.getAuthUserId());
        return handle;
    }

    /**
     * Remplace un identifiant GENERE par celui que derive un nouveau nom.
     *
     * <p>C'est ce qui s'execute a l'approbation d'un partenaire : son
     * « @explorateur… » genere cede la place au nom commercial. L'ancien
     * identifiant devient un alias, donc les liens deja partages continuent
     * d'aboutir.</p>
     *
     * <p>Ne fait RIEN dans trois cas, et chacun est voulu : l'identifiant a ete
     * choisi explicitement ({@code CHOSEN}) ; le nouveau nom ne donne rien
     * d'exploitable ; le candidat est deja l'identifiant courant.</p>
     *
     * @return le nouvel identifiant, ou {@code null} si rien n'a change
     */
    @Transactional
    public String renameGenerated(UserProfileEntity profile, String preferredName) {
        if ("CHOSEN".equals(profile.getHandleSource())) {
            log.info("event=PUBLIC_HANDLE_KEPT_CHOSEN authUserId={}", profile.getAuthUserId());
            return null;
        }
        String candidate = PublicHandle.from(preferredName);
        if (candidate == null) {
            return null;
        }
        String previous = profile.getPublicHandle();
        if (candidate.equals(previous)) {
            return null;
        }
        String handle = available(candidate, profile.getAuthUserId());
        if (handle.equals(previous)) {
            return null;
        }
        if (previous != null) {
            // L'ancien identifiant survit : un lien partage doit aboutir, et
            // personne d'autre ne doit pouvoir le reprendre.
            aliases.save(new HandleAliasEntity(previous, profile.getAuthUserId(), Instant.now()));
        }
        profile.setPublicHandle(handle);
        profile.setHandleSource("GENERATED");
        profiles.save(profile);
        log.info("event=PUBLIC_HANDLE_RENAMED authUserId={} aliasKept={}",
                profile.getAuthUserId(), previous != null);
        return handle;
    }

    /**
     * Le premier identifiant libre a partir d'un candidat.
     *
     * <p>« Libre » veut dire : porte par aucun autre profil ET par aucun alias.
     * Le compte lui-meme ne se bloque pas -- il peut reprendre son propre
     * identifiant.</p>
     *
     * <p>Sans candidat exploitable -- nom vide, trop court, mot reserve -- on ne
     * retombe JAMAIS sur « explorateur » : l'identifiant est construit sur les
     * premiers caracteres de l'identifiant interne, qui est unique par
     * construction. Illisible, mais vrai et unique.</p>
     */
    private String available(String candidate, String authUserId) {
        String base = candidate != null ? candidate : neutralHandle(authUserId);
        if (isFree(base, authUserId)) {
            return base;
        }
        for (int attempt = 2; attempt <= MAX_ATTEMPTS; attempt++) {
            String suffixed = PublicHandle.withSuffix(base, attempt);
            if (isFree(suffixed, authUserId)) {
                return suffixed;
            }
        }
        // Cinquante collisions sur le meme nom : on abandonne le nom.
        return neutralHandle(authUserId);
    }

    private boolean isFree(String handle, String authUserId) {
        boolean takenByAnother = profiles.findByPublicHandle(handle)
                .filter(other -> !other.getAuthUserId().equals(authUserId))
                .isPresent();
        boolean isAlias = aliases.findById(handle)
                .filter(alias -> !alias.getAuthUserId().equals(authUserId))
                .isPresent();
        return !takenByAnother && !isAlias;
    }

    /** « yy-3f8c2a1b » : lisible comme un identifiant, et unique par construction. */
    private String neutralHandle(String authUserId) {
        String digits = authUserId == null ? "" : authUserId.replaceAll("[^a-zA-Z0-9]", "").toLowerCase(java.util.Locale.ROOT);
        String tail = digits.length() > 8 ? digits.substring(digits.length() - 8) : digits;
        String handle = "yy-" + (tail.isEmpty() ? "compte" : tail);
        return handle.length() > PublicHandle.MAX_LENGTH
                ? handle.substring(0, PublicHandle.MAX_LENGTH) : handle;
    }
}
