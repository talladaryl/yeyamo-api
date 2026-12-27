package com.yeyamo_mobile.api.user_service.application;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.yeyamo_mobile.api.user_service.application.exception.UserProfileException;
import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.AccountState;
import com.yeyamo_mobile.api.user_service.domain.model.Block;
import com.yeyamo_mobile.api.user_service.domain.model.Follow;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileStatus;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.BlockEntity;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.FollowEntity;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataFollowRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.MuteEntity;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataMuteRepository;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.FeedAuthorIdentityResponse;

@Service
public class SocialGraphService {
    private static final Logger log = LoggerFactory.getLogger(SocialGraphService.class);
    
    private final UserProfileRepository profileRepository;
    private final SpringDataFollowRepository followRepository;
    private final SpringDataBlockRepository blockRepository;
    private final SpringDataMuteRepository muteRepository;
    private final OutboxPort outbox;

    /** C5 K2. Qui porte le badge « partenaire certifie ». */
    private final com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService certification;

    /** T2-A 2.2. LA regle de blocage, la meme pour toutes les surfaces. */
    private final BlockPolicy blockPolicy;

    public SocialGraphService(
            UserProfileRepository profileRepository,
            SpringDataFollowRepository followRepository,
            SpringDataBlockRepository blockRepository,
            SpringDataMuteRepository muteRepository,
            OutboxPort outbox,
            com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService certification) {
        this(profileRepository, followRepository, blockRepository, muteRepository, outbox, certification,
                new BlockPolicy(blockRepository));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SocialGraphService(
            UserProfileRepository profileRepository,
            SpringDataFollowRepository followRepository,
            SpringDataBlockRepository blockRepository,
            SpringDataMuteRepository muteRepository,
            OutboxPort outbox,
            com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService certification,
            BlockPolicy blockPolicy) {
        this.profileRepository = profileRepository;
        this.followRepository = followRepository;
        this.blockRepository = blockRepository;
        this.muteRepository = muteRepository;
        this.outbox = outbox;
        this.certification = certification;
        this.blockPolicy = blockPolicy;
    }

    // ─── FOLLOW OPERATIONS ──────────────────────────────────────────────────────

    @Transactional
    public void follow(String followerAuthId, UUID followeeId, String correlationId) {
        UUID followerId = getProfileId(followerAuthId);
        UserProfile followee = requireProfile(followeeId);
        if (followerId.equals(followeeId)) {
            throw new UserProfileException("CANNOT_FOLLOW_YOURSELF", "Vous ne pouvez pas vous suivre vous-même", HttpStatus.BAD_REQUEST);
        }

        /*
         * T2-A 2.1 et 2.3. La MEME regle que partout ailleurs, et un code qui
         * distingue les deux cas.
         *
         * <p>Le refus etait indifferencie : celui qui avait lui-meme bloque
         * l'autre recevait « Impossible de suivre cet utilisateur », sans
         * aucun moyen d'apprendre qu'il en etait l'auteur ni de revenir
         * dessus. Quand c'est le spectateur qui bloque, on le lui dit et
         * l'application propose « Debloquer ».</p>
         *
         * <p>Dans l'autre sens, le message reste volontairement neutre :
         * reveler « cette personne vous a bloque » serait une fuite
         * d'information sur une decision qui ne regarde que l'autre compte.</p>
         */
        if (blockPolicy.blockedByViewer(followerId, followeeId)) {
            throw new UserProfileException("FOLLOW_BLOCKED_BY_VIEWER",
                    "Vous avez bloqué ce compte. Débloquez-le pour pouvoir vous y abonner.",
                    HttpStatus.FORBIDDEN);
        }
        if (blockPolicy.blocked(followerId, followeeId)) {
            throw new UserProfileException("CANNOT_FOLLOW_BLOCKED_USER", "Impossible de suivre cet utilisateur", HttpStatus.FORBIDDEN);
        }

        // Vérifier que le follow n'existe pas déjà
        if (followRepository.existsByIdFollowerIdAndIdFolloweeId(followerId, followeeId)) {
            return; // Idempotent
        }

        Follow follow = Follow.create(followerId, followeeId);
        followRepository.save(FollowEntity.from(follow));
        log.info("event=FOLLOW_PERSISTED followerProfileId={} followeeProfileId={} correlationId={}", followerId, followeeId, correlationId);

        // Event pour notification
        outbox.append("social.followed", followeeId, followerAuthId, correlationId,
                java.util.Map.of("followerId", followerId.toString(), "profileId", followerId.toString(), "followerAuthUserId", followerAuthId,
                        "followeeId", followeeId.toString(), "followeeAuthUserId", followee.getAuthUserId()));
    }

    @Transactional
    public void unfollow(String followerAuthId, UUID followeeId, String correlationId) {
        UUID followerId = getProfileId(followerAuthId);
        requireProfile(followeeId);

        FollowEntity.FollowId id = new FollowEntity.FollowId(followerId, followeeId);
        if (followRepository.existsById(id)) {
            followRepository.deleteById(id);
            log.info("event=FOLLOW_REMOVED followerProfileId={} followeeProfileId={} correlationId={}", followerId, followeeId, correlationId);
            
            outbox.append("social.unfollowed", followeeId, followerAuthId, correlationId,
                    java.util.Map.of("followerId", followerId.toString(), "followeeId", followeeId.toString()));
        }
    }

    @Transactional
    public void removeFollower(String ownerAuthId, UUID followerId, String correlationId) {
        UUID ownerId = getProfileId(ownerAuthId);
        requireProfile(followerId);
        FollowEntity.FollowId id = new FollowEntity.FollowId(followerId, ownerId);
        if (followRepository.existsById(id)) {
            followRepository.deleteById(id);
            outbox.append("social.follower_removed", followerId, ownerAuthId, correlationId,
                    java.util.Map.of("ownerId", ownerId.toString(), "followerId", followerId.toString()));
        }
    }

    @Transactional(readOnly = true)
    public Page<UserProfile> getFollowing(String authUserId, Pageable pageable) {
        return getFollowing(getProfileId(authUserId), pageable);
    }

    @Transactional(readOnly = true)
    public List<String> getFollowingAuthUserIds(String authUserId) {
        return getFollowing(authUserId, PageRequest.of(0, 1_000))
                .getContent().stream()
                .map(UserProfile::getAuthUserId)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<UserProfile> getFollowing(UUID userId, Pageable pageable) {
        requireProfile(userId);
        Page<FollowEntity> follows = followRepository.findFollowing(userId, pageable);
        
        List<UUID> followeeIds = follows.getContent().stream()
                .map(FollowEntity::getFolloweeId)
                .collect(Collectors.toList());
        
        List<UserProfile> profiles = profileRepository.findByIdIn(followeeIds);
        
        return follows.map(f -> profiles.stream()
                .filter(p -> p.getId().equals(f.getFolloweeId()))
                .findFirst()
                .orElse(null))
                .map(p -> p);
    }

    @Transactional(readOnly = true)
    public Page<UserProfile> getFollowers(String authUserId, Pageable pageable) {
        return getFollowers(getProfileId(authUserId), pageable);
    }

    @Transactional(readOnly = true)
    public Page<UserProfile> getFollowers(UUID userId, Pageable pageable) {
        requireProfile(userId);
        Page<FollowEntity> follows = followRepository.findFollowers(userId, pageable);
        
        List<UUID> followerIds = follows.getContent().stream()
                .map(FollowEntity::getFollowerId)
                .collect(Collectors.toList());
        
        List<UserProfile> profiles = profileRepository.findByIdIn(followerIds);
        
        return follows.map(f -> profiles.stream()
                .filter(p -> p.getId().equals(f.getFollowerId()))
                .findFirst()
                .orElse(null))
                .map(p -> p);
    }

    @Transactional(readOnly = true)
    public long countFollowing(String authUserId) {
        return countFollowing(getProfileId(authUserId));
    }

    @Transactional(readOnly = true)
    public long countFollowing(UUID profileId) {
        requireProfile(profileId);
        return followRepository.countFollowing(profileId);
    }

    @Transactional(readOnly = true)
    public long countFollowers(String authUserId) {
        return countFollowers(getProfileId(authUserId));
    }

    @Transactional(readOnly = true)
    public long countFollowers(UUID profileId) {
        requireProfile(profileId);
        return followRepository.countFollowers(profileId);
    }

    @Transactional(readOnly = true)
    public boolean isFollowing(String followerAuthId, UUID followeeId) {
        UUID followerId = getProfileId(followerAuthId);
        requireProfile(followeeId);
        return followRepository.existsByIdFollowerIdAndIdFolloweeId(followerId, followeeId);
    }

    // ─── BLOCK OPERATIONS ───────────────────────────────────────────────────────

    @Transactional
    public void block(String blockerAuthId, UUID blockedId, String correlationId) {
        UUID blockerId = getProfileId(blockerAuthId);
        UserProfile blocked = requireProfile(blockedId);
        if (blockerId.equals(blockedId)) {
            throw new UserProfileException("CANNOT_BLOCK_YOURSELF", "Vous ne pouvez pas vous bloquer vous-même", HttpStatus.BAD_REQUEST);
        }

        // Idempotent
        if (blockRepository.existsByIdBlockerIdAndIdBlockedId(blockerId, blockedId)) {
            return;
        }

        // Supprimer les follows dans les deux sens
        FollowEntity.FollowId followId1 = new FollowEntity.FollowId(blockerId, blockedId);
        FollowEntity.FollowId followId2 = new FollowEntity.FollowId(blockedId, blockerId);
        followRepository.deleteById(followId1);
        followRepository.deleteById(followId2);

        // Créer le block
        Block block = Block.create(blockerId, blockedId);
        blockRepository.save(BlockEntity.from(block));

        outbox.append("social.blocked", blockedId, blockerAuthId, correlationId,
                blockPayload(blockerId, blockedId, blockerAuthId, blocked.getAuthUserId()));
    }

    @Transactional
    public void unblock(String blockerAuthId, UUID blockedId, String correlationId) {
        UUID blockerId = getProfileId(blockerAuthId);
        UserProfile blocked = requireProfile(blockedId);

        BlockEntity.BlockId id = new BlockEntity.BlockId(blockerId, blockedId);
        if (blockRepository.existsById(id)) {
            blockRepository.deleteById(id);

            outbox.append("social.unblocked", blockedId, blockerAuthId, correlationId,
                    blockPayload(blockerId, blockedId, blockerAuthId, blocked.getAuthUserId()));
        }
    }

    /**
     * Le contenu d'un evenement de blocage (H1.2).
     *
     * <p><strong>Pourquoi les identifiants d'authentification s'y ajoutent.</strong>
     * Les deux identifiants de profil ne disent rien aux autres services, qui ne
     * connaissent que les identifiants d'authentification : feed-service classe
     * ses publications par {@code authorId}, qui est un identifiant
     * d'authentification. Un consommateur ne pouvait donc rien faire d'un
     * {@code social.blocked}, et ne savait rien des blocages tant que la route
     * interne de user-service repondait -- c'est exactement ce qui a rendu le fil
     * indisponible pendant trente heures. {@code social.muted} porte ces deux
     * champs depuis le debut ; les evenements de blocage s'alignent dessus.</p>
     *
     * <p>Ce sont des AJOUTS : {@code blockerId} et {@code blockedId} restent en
     * place et au meme format, donc aucun consommateur existant ne change. Un
     * identifiant absent n'est pas ecrit plutot que d'etre ecrit vide, pour que le
     * consommateur distingue « inconnu » de « vide ».</p>
     */
    private java.util.Map<String, Object> blockPayload(
            UUID blockerId, UUID blockedId, String blockerAuthUserId, String blockedAuthUserId) {
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("blockerId", blockerId.toString());
        payload.put("blockedId", blockedId.toString());
        if (blockerAuthUserId != null && !blockerAuthUserId.isBlank()) {
            payload.put("blockerAuthUserId", blockerAuthUserId);
        }
        if (blockedAuthUserId != null && !blockedAuthUserId.isBlank()) {
            payload.put("blockedAuthUserId", blockedAuthUserId);
        }
        return payload;
    }

    @Transactional(readOnly = true)
    public List<UUID> getBlockedUserIds(String authUserId) {
        UUID userId = getProfileId(authUserId);
        return blockRepository.findBlockedIds(userId);
    }

    @Transactional(readOnly = true)
    public List<UserProfile> getBlockedUsers(String authUserId) {
        return profileRepository.findByIdIn(getBlockedUserIds(authUserId));
    }

    /**
     * Les comptes qu'un utilisateur ne doit pas voir apparaitre dans ses propres
     * listes : ceux qu'il a bloques, et ceux qui l'ont bloque (C5 K4).
     *
     * <p>Rendu en identifiants d'authentification, parce que les autres services
     * ne connaissent pas les identifiants de profil. La liste est celle d'un seul
     * compte : elle tient en quelques entrees.</p>
     */
    @Transactional(readOnly = true)
    public List<String> hiddenAuthUserIds(String authUserId) {
        UUID userId = getProfileId(authUserId);
        java.util.Set<UUID> hidden = blockPolicy.hiddenFor(userId);
        if (hidden.isEmpty()) return List.of();
        return profileRepository.findByIdIn(List.copyOf(hidden)).stream()
                .map(UserProfile::getAuthUserId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
    }

    /**
     * Les blocages, par pages, en identifiants d'authentification (AP 1.4).
     *
     * <p>Lecture seule, bornee a 500 couples par page : au-dela, c'est l'appelant
     * qui devrait paginer plus finement, pas nous qui devrions tout charger.</p>
     *
     * <p>Aucune trace : un couple de blocage dit qui evite qui, et cela n'a rien a
     * faire dans un journal.</p>
     */
    @Transactional(readOnly = true)
    public com.yeyamo_mobile.api.user_service.interfaces.rest.InternalSocialVisibilityController.BlockPage
            blockPairsAfter(String afterBlocker, String afterBlocked, int size) {
        int pageSize = Math.max(1, Math.min(500, size));
        java.util.List<Object[]> rows = blockRepository.findBlockPairsAfter(
                blank(afterBlocker), blank(afterBlocked),
                org.springframework.data.domain.PageRequest.of(0, pageSize));
        java.util.List<com.yeyamo_mobile.api.user_service.interfaces.rest
                .InternalSocialVisibilityController.BlockPair> items = rows.stream()
                .map(row -> new com.yeyamo_mobile.api.user_service.interfaces.rest
                        .InternalSocialVisibilityController.BlockPair(
                        String.valueOf(row[0]), String.valueOf(row[1])))
                .toList();
        boolean last = items.size() < pageSize;
        return new com.yeyamo_mobile.api.user_service.interfaces.rest
                .InternalSocialVisibilityController.BlockPage(items,
                last || items.isEmpty() ? null : items.get(items.size() - 1).blockerAuthUserId(),
                last || items.isEmpty() ? null : items.get(items.size() - 1).blockedAuthUserId());
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    @Transactional
    public void mute(String muterAuthId, UUID mutedId, String correlationId) {
        UUID muterId = getProfileId(muterAuthId);
        UserProfile muted = requireProfile(mutedId);
        if (muterId.equals(mutedId)) {
            throw new UserProfileException("CANNOT_MUTE_YOURSELF", "Vous ne pouvez pas vous mettre en sourdine", HttpStatus.BAD_REQUEST);
        }
        if (muteRepository.existsByIdMuterIdAndIdMutedId(muterId, mutedId)) return;
        muteRepository.save(new MuteEntity(muterId, mutedId));
        outbox.append("social.muted", mutedId, muterAuthId, correlationId,
                java.util.Map.of("muterProfileId", muterId.toString(), "mutedProfileId", mutedId.toString(),
                        "muterAuthUserId", muterAuthId, "mutedAuthUserId", muted.getAuthUserId()));
    }

    @Transactional
    public void unmute(String muterAuthId, UUID mutedId, String correlationId) {
        UUID muterId = getProfileId(muterAuthId);
        UserProfile muted = requireProfile(mutedId);
        MuteEntity.MuteId id = new MuteEntity.MuteId(muterId, mutedId);
        if (!muteRepository.existsById(id)) return;
        muteRepository.deleteById(id);
        outbox.append("social.unmuted", mutedId, muterAuthId, correlationId,
                java.util.Map.of("muterProfileId", muterId.toString(), "mutedProfileId", mutedId.toString(),
                        "muterAuthUserId", muterAuthId, "mutedAuthUserId", muted.getAuthUserId()));
    }

    @Transactional(readOnly = true)
    public List<UserProfile> getMutedUsers(String authUserId) {
        return profileRepository.findByIdIn(muteRepository.findMutedIds(getProfileId(authUserId)));
    }

    /**
     * Resolves content-authors in one query for a logged-in viewer.  It is the
     * canonical bridge between content.authorId (auth subject) and the social
     * profile UUID expected by follow/profile navigation.
     */
    @Transactional(readOnly = true)
    public List<FeedAuthorIdentityResponse> resolveContentAuthorIdentities(
            String viewerAuthUserId, List<String> authUserIds) {
        if (authUserIds == null || authUserIds.isEmpty()) return List.of();
        UUID viewerProfileId = getProfileId(viewerAuthUserId);
        List<String> requestedAuthUserIds = authUserIds.stream()
                        .filter(id -> id != null && !id.isBlank())
                        .distinct()
                        .limit(50)
                        .toList();
        List<UserProfile> foundProfiles = profileRepository.findByAuthUserIdIn(requestedAuthUserIds);
        /*
         * T2-A 1.1 et 2.2. Les deux seules raisons de masquer un auteur, lues
         * UNE fois pour tout le lot : son compte n'est pas actif, ou un blocage
         * reel s'applique. La visibilite du profil n'en fait plus partie -- un
         * compte prive gardait son nom pour son titulaire et le perdait pour
         * tous les autres, ce qui rendait « Profil indisponible » et un
         * `profileId` nul sous chacune de ses publications.
         */
        java.util.Set<UUID> hidden = blockPolicy.hiddenFor(viewerProfileId);
        List<UserProfile> visibleProfiles = foundProfiles.stream()
                .filter(profile -> profile.isNamedTo(viewerAuthUserId) && !hidden.contains(profile.getId()))
                .toList();
        var foundAuthUserIds = foundProfiles.stream().map(UserProfile::getAuthUserId).collect(Collectors.toSet());
        var visibleAuthUserIds = visibleProfiles.stream().map(UserProfile::getAuthUserId).collect(Collectors.toSet());
        var missingAuthUserIds = requestedAuthUserIds.stream().filter(id -> !foundAuthUserIds.contains(id)).toList();
        var notVisibleAuthUserIds = requestedAuthUserIds.stream().filter(id -> foundAuthUserIds.contains(id) && !visibleAuthUserIds.contains(id)).toList();
        log.info("event=CONTENT_AUTHOR_IDENTITIES_RESOLVED viewerAuthUserId={} requested={} found={} resolved={} missingAuthUserIds={} notVisibleAuthUserIds={}",
                viewerAuthUserId, requestedAuthUserIds.size(), foundProfiles.size(), visibleProfiles.size(),
                missingAuthUserIds, notVisibleAuthUserIds);
        // Une identite par identifiant demande, dans l'ordre de la demande : un
        // profil masque ou efface doit produire une ligne, sinon le mobile ne
        // peut pas distinguer « compte supprime » de « profil indisponible » et
        // affiche le meme repli dans les deux cas.
        java.util.Map<String, UserProfile> byAuthUserId = foundProfiles.stream()
                .collect(Collectors.toMap(UserProfile::getAuthUserId, java.util.function.Function.identity(),
                        (first, second) -> first));
        // C5 K2. UNE lecture de la projection pour tout le lot, sur les seuls
        // profils visibles : un profil masque ne porte pas de badge de toute facon.
        java.util.Set<String> certifiedOwners = certification.certifiedAmong(visibleAuthUserIds);
        return requestedAuthUserIds.stream()
                .map(authUserId -> identity(byAuthUserId.get(authUserId), authUserId, viewerAuthUserId,
                        viewerProfileId, certifiedOwners, hidden))
                .toList();
    }

    /**
     * La meme identite, en sachant qui est certifie (C5 K2).
     *
     * <p>{@code certifiedOwners} est calcule UNE fois pour tout le lot : le fil
     * demande jusqu'a cinquante auteurs d'un coup, et interroger la projection par
     * auteur multiplierait les allers-retours a la base par le nombre de
     * publications affichees.</p>
     *
     * <p>Un profil efface ou indisponible ne porte jamais de badge : on ne certifie
     * pas ce qu'on ne montre pas.</p>
     */
    private FeedAuthorIdentityResponse identity(UserProfile profile, String authUserId, String viewerAuthUserId,
            UUID viewerProfileId, java.util.Set<String> certifiedOwners, java.util.Set<UUID> hidden) {
        /*
         * T2-A 1.4. Un compte sans profil n'est pas un refus.
         *
         * <p>auth 1 n'a pas de profil social, et n'en aura pas : c'est un compte
         * de console. Rendre « Profil indisponible » pour lui ferait croire a un
         * blocage ou a une suppression ; « Compte YeYamo » dit ce qui est.</p>
         */
        if (profile == null) return FeedAuthorIdentityResponse.unknown(authUserId);
        AccountState state = AccountState.of(profile, viewerAuthUserId, hidden.contains(profile.getId()));
        return switch (state) {
            case DELETED -> FeedAuthorIdentityResponse.deleted(profile);
            case UNAVAILABLE -> FeedAuthorIdentityResponse.unavailable(authUserId);
            case ACTIVE -> FeedAuthorIdentityResponse.from(profile,
                    viewerProfileId != null
                            && followRepository.existsByIdFollowerIdAndIdFolloweeId(viewerProfileId, profile.getId()),
                    certifiedOwners.contains(profile.getAuthUserId()));
        };
    }

    @Transactional(readOnly = true)
    public List<FeedAuthorIdentityResponse> resolveMessagingIdentities(
            String viewerAuthUserId, List<String> authUserIds) {
        // Requiring the viewer profile prevents anonymous enumeration. Only the
        // minimal presentation fields from FeedAuthorIdentityResponse are exposed.
        UUID viewerProfileId = getProfileId(viewerAuthUserId);
        if (authUserIds == null || authUserIds.isEmpty()) return List.of();
        List<String> requested = authUserIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .limit(50)
                .toList();
        List<UserProfile> profiles = profileRepository.findByAuthUserIdIn(requested);
        log.info("event=MESSAGING_IDENTITIES_RESOLVED viewerAuthUserId={} requested={} resolved={}",
                viewerAuthUserId, requested.size(), profiles.size());
        // Meme visibilite que le contenu. Ce resolveur l'ignorait et rendait le
        // nom reel d'un profil masque : un compte en attente de suppression
        // restait nomme dans une conversation deja ouverte. L'abonnement n'est
        // pas calcule ici, la messagerie n'en a pas l'usage.
        java.util.Map<String, UserProfile> byAuthUserId = profiles.stream()
                .collect(Collectors.toMap(UserProfile::getAuthUserId, java.util.function.Function.identity(),
                        (first, second) -> first));
        java.util.Set<String> certifiedOwners = certification.certifiedAmong(
                profiles.stream().map(UserProfile::getAuthUserId).toList());
        // T2-A 2.2. Le blocage s'applique ici aussi : la messagerie rendait le nom
        // et l'avatar d'un compte bloque, alors que le fil et le profil le
        // masquaient. L'abonnement n'est toujours pas calcule -- la messagerie
        // n'en a pas l'usage -- d'ou le `null` conserve.
        java.util.Set<UUID> hidden = blockPolicy.hiddenFor(viewerProfileId);
        return requested.stream()
                .map(authUserId -> identity(byAuthUserId.get(authUserId), authUserId, viewerAuthUserId, null,
                        certifiedOwners, hidden))
                .toList();
    }

    /**
     * Le profil social d'un compte, tel que ce spectateur peut le voir.
     *
     * <p>T2-A 1.3. Un compte ACTIF n'est plus refuse : un profil prive repond
     * desormais 200, avec son nom, son avatar et son badge, et
     * {@code contentVisible} a faux. C'est l'ecran qui masque le contenu, pas la
     * route qui refuse le profil -- un refus produisait « Profil indisponible »
     * pour un compte parfaitement vivant.</p>
     *
     * <p>Restent refuses : un profil efface, un profil masque pendant le delai de
     * suppression, et un blocage reel dans un sens ou dans l'autre (T2-A 2.2 : la
     * meme regle que l'abonnement). Le blocage repond avec <strong>deux codes
     * distincts</strong> : celui qui a pose le blocage a le droit de le savoir et
     * de le retirer ; celui qui le subit ne doit rien apprendre.</p>
     */
    @Transactional(readOnly = true)
    public UserProfile publicSocialProfile(String viewerAuthUserId, UUID profileId) {
        UserProfile profile = requireProfile(profileId);
        UUID viewerProfileId = getProfileId(viewerAuthUserId);
        if (blockPolicy.blockedByViewer(viewerProfileId, profileId)) {
            throw new UserProfileException("PROFILE_BLOCKED_BY_VIEWER",
                    "Vous avez bloqué ce compte", HttpStatus.FORBIDDEN);
        }
        if (blockPolicy.blocked(viewerProfileId, profileId)) {
            throw new UserProfileException("PROFILE_NOT_ACCESSIBLE", "Ce profil n'est pas accessible", HttpStatus.FORBIDDEN);
        }
        if (!profile.isNamedTo(viewerAuthUserId)) {
            throw new UserProfileException("PROFILE_NOT_ACCESSIBLE", "Ce profil n'est pas accessible", HttpStatus.FORBIDDEN);
        }
        return profile;
    }

    /** Si le CONTENU de ce profil est ouvert a ce spectateur (T2-A 1.3). */
    @Transactional(readOnly = true)
    public boolean isContentVisible(String viewerAuthUserId, UserProfile profile) {
        return canSeeContentOf(viewerAuthUserId, profile);
    }

    /**
     * Si ce spectateur peut voir le CONTENU de cet auteur (T2-A, contrôle 1).
     *
     * <p><strong>La regle appliquee PAR LE SERVEUR.</strong> Depuis que l'en-tete
     * d'un profil prive repond 200, c'est cette methode -- et non l'application --
     * qui ferme son contenu. Les services de contenu l'interrogent avant de
     * rendre les publications d'un auteur.</p>
     *
     * <ul>
     *   <li>son titulaire voit toujours son propre contenu ;</li>
     *   <li>un compte sans profil social n'a aucun reglage de confidentialite :
     *       son contenu reste public, comme avant ;</li>
     *   <li>un compte efface ou masque ne montre rien ;</li>
     *   <li>un blocage reel, dans un sens ou dans l'autre, ferme tout ;</li>
     *   <li>{@code PUBLIC} : ouvert ; {@code FOLLOWERS_ONLY} : ouvert aux seuls
     *       abonnes ; {@code PRIVATE} : son titulaire seul.</li>
     * </ul>
     *
     * @param viewerAuthUserId nul pour une lecture anonyme : seul un profil
     *   {@code PUBLIC} est alors ouvert.
     */
    @Transactional(readOnly = true)
    public boolean canSeeContentOf(String viewerAuthUserId, String authorAuthUserId) {
        if (authorAuthUserId == null || authorAuthUserId.isBlank()) return false;
        if (authorAuthUserId.equals(viewerAuthUserId)) return true;
        UserProfile author = profileRepository.findByAuthUserId(authorAuthUserId).orElse(null);
        if (author == null) return true;
        return canSeeContentOf(viewerAuthUserId, author);
    }

    private boolean canSeeContentOf(String viewerAuthUserId, UserProfile author) {
        if (author.getAuthUserId().equals(viewerAuthUserId)) return true;
        if (author.getStatus() != ProfileStatus.ACTIVE) return false;
        UUID viewerProfileId = viewerAuthUserId == null ? null
                : profileRepository.findByAuthUserId(viewerAuthUserId).map(UserProfile::getId).orElse(null);
        if (blockPolicy.blocked(viewerProfileId, author.getId())) return false;
        return switch (author.getVisibility()) {
            case PUBLIC -> true;
            case FOLLOWERS_ONLY -> viewerProfileId != null
                    && followRepository.existsByIdFollowerIdAndIdFolloweeId(viewerProfileId, author.getId());
            case PRIVATE -> false;
        };
    }

    /**
     * Parmi ces comptes, ceux dont le contenu est PUBLIC (T2-A, contrôle 1).
     *
     * <p>Pour les surfaces ANONYMES -- le fil public et les publications d'un
     * auteur servies sans jeton. Un lot, et non un appel par auteur : le fil
     * public rend vingt publications d'un coup.</p>
     *
     * <p>Un compte sans profil social est rendu tel quel : il n'a aucun reglage
     * de confidentialite, et son contenu etait deja public.</p>
     */
    @Transactional(readOnly = true)
    public List<String> publicContentAuthors(List<String> authUserIds) {
        if (authUserIds == null || authUserIds.isEmpty()) return List.of();
        List<String> requested = authUserIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .limit(100)
                .toList();
        if (requested.isEmpty()) return List.of();
        java.util.Map<String, UserProfile> byAuthUserId = profileRepository.findByAuthUserIdIn(requested).stream()
                .collect(Collectors.toMap(UserProfile::getAuthUserId, java.util.function.Function.identity(),
                        (first, second) -> first));
        return requested.stream()
                .filter(authUserId -> {
                    UserProfile profile = byAuthUserId.get(authUserId);
                    if (profile == null) return true;
                    return profile.getStatus() == ProfileStatus.ACTIVE
                            && profile.getVisibility() == ProfileVisibility.PUBLIC;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public UserProfile getSocialSettings(String authUserId) {
        return getProfile(authUserId);
    }

    @Transactional
    public UserProfile updateSocialSettings(
            String authUserId,
            SocialSettingsUpdate update,
            String correlationId) {
        UserProfile profile = getProfile(authUserId);
        profile.updateSocialSettings(
                update.profileVisibility(),
                update.showActivity(),
                update.showFollowers(),
                update.showFollowing(),
                update.notifyNewFollowers(),
                update.notifyFollowRequests(),
                update.notifyMentions(),
                update.notifyActivityUpdates(),
                update.allowSuggestions(),
                update.allowMessagesFromStrangers());
        UserProfile saved = profileRepository.save(profile);
        outbox.append("social.settings_updated", saved.getId(), authUserId, correlationId,
                java.util.Map.of("profileId", saved.getId().toString()));
        return saved;
    }

    // ─── SUGGESTIONS ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<UserProfile> getSuggestions(String authUserId, int limit) {
        UUID userId = getProfileId(authUserId);
        
        // Récupérer les suggestions de 2ème degré (amis d'amis)
        List<UUID> suggestedIds = followRepository.findSecondDegreeSuggestions(
                userId, 
                PageRequest.of(0, limit * 2)); // On en prend plus pour filtrer ensuite
        
        // T2-A 2.2. La meme regle de blocage que partout ailleurs, en deux requetes.
        java.util.Set<UUID> hidden = blockPolicy.hiddenFor(userId);

        List<UserProfile> suggestions = profileRepository.findByIdIn(suggestedIds).stream()
                .filter(p -> p.getStatus() == ProfileStatus.ACTIVE)
                .filter(p -> !hidden.contains(p.getId()))
                .limit(limit)
                .collect(Collectors.toList());

        if (suggestions.size() < limit) {
            var excluded = new java.util.HashSet<UUID>();
            excluded.add(userId);
            excluded.addAll(followRepository.findFollowingIds(userId));
            excluded.addAll(hidden);
            excluded.addAll(suggestions.stream().map(UserProfile::getId).toList());
            profileRepository.searchPublic("", PageRequest.of(0, Math.max(limit * 3, 20))).stream()
                    .filter(p -> p.getStatus() == ProfileStatus.ACTIVE)
                    .filter(p -> !excluded.contains(p.getId()))
                    .limit(limit - suggestions.size())
                    .forEach(suggestions::add);
        }
        
        return suggestions;
    }

    // ─── SEARCH ─────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<UserProfile> searchUsers(String query, Pageable pageable, String requesterAuthId) {
        UUID requesterId = getProfileId(requesterAuthId);
        // T2-A 2.2. La meme regle de blocage que partout ailleurs.
        java.util.Set<UUID> hidden = blockPolicy.hiddenFor(requesterId);

        return profileRepository.searchPublic(query, pageable)
                .map(p -> hidden.contains(p.getId()) ? null : p)
                .map(p -> p);
    }

    // ─── ACTIVITY ───────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<FollowActivity> getNetworkActivity(String authUserId, int limit) {
        UUID userId = getProfileId(authUserId);
        List<UUID> followingIds = followRepository.findFollowingIds(userId);
        
        if (followingIds.isEmpty()) {
            return List.of();
        }
        
        List<FollowEntity> recentFollows = followRepository.findRecentActivityFromFollowing(
                followingIds, 
                PageRequest.of(0, limit));
        
        // Charger les profils
        List<UUID> allIds = recentFollows.stream()
                .flatMap(f -> List.of(f.getFollowerId(), f.getFolloweeId()).stream())
                .distinct()
                .collect(Collectors.toList());
        
        List<UserProfile> profiles = profileRepository.findByIdIn(allIds);
        
        return recentFollows.stream()
                .map(f -> {
                    UserProfile follower = profiles.stream()
                            .filter(p -> p.getId().equals(f.getFollowerId()))
                            .findFirst().orElse(null);
                    UserProfile followee = profiles.stream()
                            .filter(p -> p.getId().equals(f.getFolloweeId()))
                            .findFirst().orElse(null);
                    
                    if (follower != null && followee != null) {
                        return new FollowActivity(follower, followee, f.getCreatedAt());
                    }
                    return null;
                })
                .filter(a -> a != null)
                .collect(Collectors.toList());
    }

    // ─── HELPERS ────────────────────────────────────────────────────────────────

    private UUID getProfileId(String authUserId) {
        return getProfile(authUserId).getId();
    }

    private UserProfile getProfile(String authUserId) {
        return profileRepository.findByAuthUserId(authUserId)
                .orElseThrow(() -> new UserProfileException(
                        "PROFILE_NOT_FOUND", 
                        "Profil utilisateur introuvable", 
                        HttpStatus.NOT_FOUND));
    }

    private UserProfile requireProfile(UUID profileId) {
        return profileRepository.findById(profileId)
                .orElseThrow(() -> new UserProfileException(
                        "PROFILE_NOT_FOUND", "Profil utilisateur introuvable", HttpStatus.NOT_FOUND));
    }

    // ─── NESTED CLASSES ─────────────────────────────────────────────────────────

    public record FollowActivity(
            UserProfile follower,
            UserProfile followee,
            java.time.Instant timestamp) {}

    public record SocialSettingsUpdate(
            ProfileVisibility profileVisibility,
            Boolean showActivity,
            Boolean showFollowers,
            Boolean showFollowing,
            Boolean notifyNewFollowers,
            Boolean notifyFollowRequests,
            Boolean notifyMentions,
            Boolean notifyActivityUpdates,
            Boolean allowSuggestions,
            Boolean allowMessagesFromStrangers) {
    }
}
