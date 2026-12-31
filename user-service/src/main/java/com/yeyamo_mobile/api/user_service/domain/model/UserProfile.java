package com.yeyamo_mobile.api.user_service.domain.model;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class UserProfile {
    /** Le nom affiche d'un compte efface, partout ou il a laisse un contenu. */
    public static final String DELETED_DISPLAY_NAME = "Compte supprimé";

    private UUID id;
    private String authUserId;
    private String displayName;
    /** L'identifiant public, ou {@code null} tant que le rattrapage n'est pas passe (T2-D 1.2). */
    private String publicHandle;
    /** {@code GENERATED} ou {@code CHOSEN} : un identifiant choisi n'est jamais reecrit. */
    private String handleSource;
    private String avatarUrl;
    private String bio;
    private Language language;
    private ProfileVisibility visibility;
    private ProfileStatus status;
    private boolean notificationsEnabled;
    private boolean locationSharingEnabled;
    private Long preferredRegionId;
    private boolean showActivity;
    private boolean showFollowers;
    private boolean showFollowing;
    private boolean notifyNewFollowers;
    private boolean notifyFollowRequests;
    private boolean notifyMentions;
    private boolean notifyActivityUpdates;
    private boolean allowSuggestions;
    private boolean allowMessagesFromStrangers;
    
    // Multi-country geographic fields
    private String countryCode;
    private UUID adminLevel1Id;
    private UUID adminLevel2Id;
    private UUID cityId;
    private UUID localityId;
    private String preferredLanguageCode;
    private String timezone;
    private String preferredCurrencyCode;
    private Set<String> contentCountries = new HashSet<>();
    private Set<String> contentLanguages = new HashSet<>();
    private Integer localRadiusKm;
    private boolean discoverAfricanContent;
    private Set<String> interestCodes = new HashSet<>();
    private boolean interestsOnboardingCompleted;
    private Instant lastLoginAt;
    private Instant lastActiveAt;
    
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
    /** Date du dernier evenement de cycle de vie applique (migration V8). */
    private Instant lifecycleEventAt;
    private long version;

    public static UserProfile create(String authUserId, String displayName) {
        Instant now = Instant.now();
        UserProfile profile = new UserProfile();
        profile.id = UUID.randomUUID();
        profile.authUserId = require(authUserId, "authUserId");
        profile.displayName = normalizeDisplayName(displayName);
        profile.language = Language.FRENCH;
        profile.visibility = ProfileVisibility.PUBLIC;
        profile.status = ProfileStatus.ACTIVE;
        profile.notificationsEnabled = true;
        profile.showActivity = true;
        profile.showFollowers = true;
        profile.showFollowing = true;
        profile.notifyNewFollowers = true;
        profile.notifyFollowRequests = true;
        profile.notifyMentions = true;
        profile.notifyActivityUpdates = true;
        profile.allowSuggestions = true;
        profile.allowMessagesFromStrangers = true;
        profile.discoverAfricanContent = true;
        profile.lastLoginAt = now;
        profile.lastActiveAt = now;
        profile.createdAt = now;
        profile.updatedAt = now;
        return profile;
    }

    public void update(String displayName, String avatarUrl, String bio, Language language,
            ProfileVisibility visibility) {
        this.displayName = normalizeDisplayName(displayName);
        this.avatarUrl = trimToNull(avatarUrl);
        this.bio = trimToNull(bio);
        this.language = language == null ? this.language : language;
        this.visibility = visibility == null ? this.visibility : visibility;
        this.updatedAt = Instant.now();
    }

    public void updatePreferences(boolean notificationsEnabled, boolean locationSharingEnabled, Long preferredRegionId) {
        this.notificationsEnabled = notificationsEnabled;
        this.locationSharingEnabled = locationSharingEnabled;
        this.preferredRegionId = preferredRegionId;
        this.updatedAt = Instant.now();
    }

    public void updateLocation(String countryCode, UUID adminLevel1Id, UUID adminLevel2Id, 
            UUID cityId, UUID localityId, String timezone) {
        if (countryCode != null) this.countryCode = countryCode;
        this.adminLevel1Id = adminLevel1Id;
        this.adminLevel2Id = adminLevel2Id;
        this.cityId = cityId;
        this.localityId = localityId;
        if (timezone != null) this.timezone = timezone;
        this.updatedAt = Instant.now();
    }

    /**
     * Les preferences de langue.
     *
     * <p><strong>T1.</strong> {@code interfaceLanguage} s'ajoute, et il est
     * garde par un test de nullite comme les deux autres : absent, il ne touche
     * a rien. C'est ce qui rend une requete sans ce champ identique a ce
     * qu'elle etait.</p>
     *
     * <p>Il n'ecrit QUE la colonne {@code language}. La biographie, l'avatar,
     * la visibilite, la localisation et les langues de contenu ne sont pas
     * lues ici, donc elles ne peuvent pas etre effacees.</p>
     */
    public void updateLanguagePreferences(String preferredLanguageCode, Set<String> contentLanguages,
            Language interfaceLanguage) {
        if (preferredLanguageCode != null) this.preferredLanguageCode = preferredLanguageCode;
        if (contentLanguages != null) this.contentLanguages = new HashSet<>(contentLanguages);
        if (interfaceLanguage != null) this.language = interfaceLanguage;
        this.updatedAt = Instant.now();
    }

    public void updateDiscoveryPreferences(Set<String> contentCountries, Integer localRadiusKm, 
            boolean discoverAfricanContent, String preferredCurrencyCode) {
        if (contentCountries != null) this.contentCountries = new HashSet<>(contentCountries);
        this.localRadiusKm = localRadiusKm;
        this.discoverAfricanContent = discoverAfricanContent;
        if (preferredCurrencyCode != null) this.preferredCurrencyCode = preferredCurrencyCode;
        this.updatedAt = Instant.now();
    }

    public void updateInterests(Set<String> interests, boolean completeOnboarding) {
        this.interestCodes = interests == null ? new HashSet<>() : new HashSet<>(interests);
        if (completeOnboarding) this.interestsOnboardingCompleted = true;
        this.updatedAt = Instant.now();
    }

    public boolean recordActivity(boolean login, Instant now, long throttleSeconds) {
        if (login) this.lastLoginAt = now;
        if (!login && lastActiveAt != null && lastActiveAt.plusSeconds(throttleSeconds).isAfter(now)) return false;
        this.lastActiveAt = now;
        this.updatedAt = now;
        return true;
    }

    public void updateSocialSettings(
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
        if (profileVisibility != null) this.visibility = profileVisibility;
        if (showActivity != null) this.showActivity = showActivity;
        if (showFollowers != null) this.showFollowers = showFollowers;
        if (showFollowing != null) this.showFollowing = showFollowing;
        if (notifyNewFollowers != null) this.notifyNewFollowers = notifyNewFollowers;
        if (notifyFollowRequests != null) this.notifyFollowRequests = notifyFollowRequests;
        if (notifyMentions != null) this.notifyMentions = notifyMentions;
        if (notifyActivityUpdates != null) this.notifyActivityUpdates = notifyActivityUpdates;
        if (allowSuggestions != null) this.allowSuggestions = allowSuggestions;
        if (allowMessagesFromStrangers != null) this.allowMessagesFromStrangers = allowMessagesFromStrangers;
        this.updatedAt = Instant.now();
    }

    /**
     * Efface le profil. Le libelle est celui que le mobile affiche partout ou
     * ce compte a laisse un commentaire, un avis ou un message.
     *
     * <p>Vide aussi la localisation et les centres d'interet, qui n'etaient pas
     * touches : ce sont des donnees personnelles, et plus rien ne les exploite
     * une fois le compte parti.</p>
     */
    public void delete() {
        this.delete(null);
    }

    /** Efface le profil et fige le curseur : rien d'ulterieur ne le rouvrira. */
    public void delete(Instant occurredAt) {
        if (occurredAt != null) this.lifecycleEventAt = occurredAt;
        this.status = ProfileStatus.DELETED;
        this.deletedAt = Instant.now();
        this.updatedAt = this.deletedAt;
        this.displayName = DELETED_DISPLAY_NAME;
        this.avatarUrl = null;
        this.bio = null;
        this.locationSharingEnabled = false;
        this.notificationsEnabled = false;
        this.showActivity = false;
        this.showFollowers = false;
        this.showFollowing = false;
        this.allowSuggestions = false;
        this.allowMessagesFromStrangers = false;
        this.countryCode = null;
        this.adminLevel1Id = null;
        this.adminLevel2Id = null;
        this.cityId = null;
        this.localityId = null;
        this.preferredRegionId = null;
        this.timezone = null;
        this.localRadiusKm = null;
        this.contentCountries = new HashSet<>();
        this.contentLanguages = new HashSet<>();
        this.interestCodes = new HashSet<>();
        this.interestsOnboardingCompleted = false;
        this.discoverAfricanContent = false;
    }

    /**
     * Masque le profil pendant le delai de grace, sans rien detruire.
     *
     * <p>{@code INACTIVE} suffit : {@link #isVisibleTo} refuse tout statut autre
     * qu'{@code ACTIVE}, donc le profil quitte d'un coup les recherches, les
     * suggestions, les listes d'abonnes et le resolveur d'identites. Aucun
     * nouveau statut n'est introduit, et {@code INACTIVE} n'etait utilise
     * nulle part ailleurs.</p>
     *
     * <p>Idempotent : rejouer l'evenement ne change rien.</p>
     */
    public void maskForPendingDeletion(Instant occurredAt) {
        if (!acceptLifecycleEvent(occurredAt)) return;
        this.status = ProfileStatus.INACTIVE;
        this.updatedAt = Instant.now();
    }

    /**
     * Rend le profil visible a nouveau, exactement comme avant le masquage.
     *
     * <p>Rien n'a ete detruit, donc il n'y a rien a restaurer : seul le statut
     * revient. Un profil deja efface n'est jamais ressuscite.</p>
     */
    public void cancelPendingDeletion(Instant occurredAt) {
        if (!acceptLifecycleEvent(occurredAt)) return;
        this.status = ProfileStatus.ACTIVE;
        this.updatedAt = Instant.now();
    }

    /**
     * Decide si cet evenement de cycle doit etre applique, et avance le curseur.
     *
     * <p>Deux refus : un profil deja efface est <strong>absorbant</strong>, plus
     * rien ne le change ; et un evenement anterieur au dernier applique est
     * ignore, pour qu'un {@code user.deletion_requested} arrive en retard ne
     * remasque pas un compte deja reactive.</p>
     *
     * <p>Une date nulle est acceptee : un producteur qui n'envoie pas
     * {@code occurredAt} garde l'ancien comportement, le plus recent gagne.</p>
     */
    private boolean acceptLifecycleEvent(Instant occurredAt) {
        if (status == ProfileStatus.DELETED) return false;
        if (occurredAt != null && lifecycleEventAt != null && occurredAt.isBefore(lifecycleEventAt)) return false;
        if (occurredAt != null) this.lifecycleEventAt = occurredAt;
        return true;
    }

    /**
     * Si ce spectateur peut voir le CONTENU de ce profil.
     *
     * <p>Inchange : un profil prive ou reserve a ses abonnes ne montre son
     * contenu qu'a son titulaire. Ce qui a change, c'est que cette regle ne
     * decide plus du NOM -- voir {@link #isNamedTo}.</p>
     */
    public boolean isVisibleTo(String requesterAuthUserId) {
        if (status != ProfileStatus.ACTIVE) return false;
        if (authUserId.equals(requesterAuthUserId)) return true;
        return visibility == ProfileVisibility.PUBLIC;
    }

    /**
     * Si ce spectateur peut voir le NOM de ce profil (T2-A 1.3).
     *
     * <p><strong>Un compte ACTIF n'est jamais « indisponible ».</strong> C'etait
     * le defaut : {@link #isVisibleTo} decidait des deux a la fois, donc un
     * profil simplement PRIVE perdait son nom, son avatar et son badge partout
     * ou il avait laisse une publication, un commentaire ou un message. Le
     * compte fonctionnait pourtant parfaitement pour son titulaire -- c'est
     * exactement le symptome rapporte : « il apparait Profil indisponible, sans
     * photo, mais il fonctionne quand on s'y connecte ».</p>
     *
     * <p>La confidentialite reste entiere : le nom et l'avatar sont deja
     * publics par construction -- ils s'affichent sous chaque contenu que ce
     * compte a publie. Ce qui est protege, c'est le contenu, et
     * {@link #isVisibleTo} continue de le proteger.</p>
     *
     * <p>Restent « indisponibles » : un profil efface, un profil masque pendant
     * le delai de suppression ({@code INACTIVE}), et -- decide par l'appelant,
     * qui seul connait le spectateur -- un blocage reel. Le titulaire, lui, se
     * voit toujours.</p>
     */
    public boolean isNamedTo(String requesterAuthUserId) {
        if (status == ProfileStatus.DELETED) return false;
        if (authUserId.equals(requesterAuthUserId)) return true;
        return status == ProfileStatus.ACTIVE;
    }

    /** Si le CONTENU de ce profil est ouvert a ce spectateur. Alias explicite. */
    public boolean isContentVisibleTo(String requesterAuthUserId) {
        return isVisibleTo(requesterAuthUserId);
    }

    /**
     * Dernier filet du domaine.
     *
     * <p>Le repli etait {@code "Utilisateur " + authUserId}, qui affichait un
     * identifiant interne. Il applique desormais la meme regle que l'inscription
     * et retombe sur le libelle neutre de {@link DisplayNames}.</p>
     */
    private static String normalizeDisplayName(String value) {
        return DisplayNames.sanitizeOrFallback(value);
    }

    private static String require(String value, String name) {
        String normalized = trimToNull(value);
        if (normalized == null) throw new IllegalArgumentException(name + " is required");
        return normalized;
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    // Getters and Setters
    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getAuthUserId() { return authUserId; }
    public void setAuthUserId(String authUserId) { this.authUserId = authUserId; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getPublicHandle() { return publicHandle; }
    public void setPublicHandle(String value) { this.publicHandle = value; }
    public String getHandleSource() { return handleSource; }
    public void setHandleSource(String value) { this.handleSource = value; }

    /**
     * Vrai si l'identifiant a ete CHOISI par la personne (T2-D 1.2).
     *
     * <p>Un identifiant choisi n'est jamais remplace par l'approbation d'un
     * partenaire : seul un identifiant GENERE cede la place au nom commercial.
     * Un identifiant absent n'est pas « choisi » -- il n'existe simplement pas
     * encore.</p>
     */
    public boolean hasChosenHandle() {
        return "CHOSEN".equals(handleSource);
    }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public Language getLanguage() { return language; }
    public void setLanguage(Language language) { this.language = language; }
    public ProfileVisibility getVisibility() { return visibility; }
    public void setVisibility(ProfileVisibility visibility) { this.visibility = visibility; }
    public ProfileStatus getStatus() { return status; }
    public void setStatus(ProfileStatus status) { this.status = status; }
    public boolean isNotificationsEnabled() { return notificationsEnabled; }
    public void setNotificationsEnabled(boolean value) { this.notificationsEnabled = value; }
    public boolean isLocationSharingEnabled() { return locationSharingEnabled; }
    public void setLocationSharingEnabled(boolean value) { this.locationSharingEnabled = value; }
    public Long getPreferredRegionId() { return preferredRegionId; }
    public void setPreferredRegionId(Long preferredRegionId) { this.preferredRegionId = preferredRegionId; }
    public boolean isShowActivity() { return showActivity; }
    public void setShowActivity(boolean value) { this.showActivity = value; }
    public boolean isShowFollowers() { return showFollowers; }
    public void setShowFollowers(boolean value) { this.showFollowers = value; }
    public boolean isShowFollowing() { return showFollowing; }
    public void setShowFollowing(boolean value) { this.showFollowing = value; }
    public boolean isNotifyNewFollowers() { return notifyNewFollowers; }
    public void setNotifyNewFollowers(boolean value) { this.notifyNewFollowers = value; }
    public boolean isNotifyFollowRequests() { return notifyFollowRequests; }
    public void setNotifyFollowRequests(boolean value) { this.notifyFollowRequests = value; }
    public boolean isNotifyMentions() { return notifyMentions; }
    public void setNotifyMentions(boolean value) { this.notifyMentions = value; }
    public boolean isNotifyActivityUpdates() { return notifyActivityUpdates; }
    public void setNotifyActivityUpdates(boolean value) { this.notifyActivityUpdates = value; }
    public boolean isAllowSuggestions() { return allowSuggestions; }
    public void setAllowSuggestions(boolean value) { this.allowSuggestions = value; }
    public boolean isAllowMessagesFromStrangers() { return allowMessagesFromStrangers; }
    public void setAllowMessagesFromStrangers(boolean value) { this.allowMessagesFromStrangers = value; }
    
    // Geographic getters/setters
    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }
    public UUID getAdminLevel1Id() { return adminLevel1Id; }
    public void setAdminLevel1Id(UUID adminLevel1Id) { this.adminLevel1Id = adminLevel1Id; }
    public UUID getAdminLevel2Id() { return adminLevel2Id; }
    public void setAdminLevel2Id(UUID adminLevel2Id) { this.adminLevel2Id = adminLevel2Id; }
    public UUID getCityId() { return cityId; }
    public void setCityId(UUID cityId) { this.cityId = cityId; }
    public UUID getLocalityId() { return localityId; }
    public void setLocalityId(UUID localityId) { this.localityId = localityId; }
    public String getPreferredLanguageCode() { return preferredLanguageCode; }
    public void setPreferredLanguageCode(String preferredLanguageCode) { 
        this.preferredLanguageCode = preferredLanguageCode; 
    }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public String getPreferredCurrencyCode() { return preferredCurrencyCode; }
    public void setPreferredCurrencyCode(String preferredCurrencyCode) { 
        this.preferredCurrencyCode = preferredCurrencyCode; 
    }
    public Set<String> getContentCountries() { return contentCountries; }
    public void setContentCountries(Set<String> contentCountries) { 
        this.contentCountries = contentCountries; 
    }
    public Set<String> getContentLanguages() { return contentLanguages; }
    public void setContentLanguages(Set<String> contentLanguages) { 
        this.contentLanguages = contentLanguages; 
    }
    public Integer getLocalRadiusKm() { return localRadiusKm; }
    public void setLocalRadiusKm(Integer localRadiusKm) { this.localRadiusKm = localRadiusKm; }
    public boolean isDiscoverAfricanContent() { return discoverAfricanContent; }
    public void setDiscoverAfricanContent(boolean discoverAfricanContent) { 
        this.discoverAfricanContent = discoverAfricanContent; 
    }
    public Set<String> getInterestCodes() { return interestCodes; }
    public void setInterestCodes(Set<String> value) { this.interestCodes = value == null ? new HashSet<>() : value; }
    public boolean isInterestsOnboardingCompleted() { return interestsOnboardingCompleted; }
    public void setInterestsOnboardingCompleted(boolean value) { this.interestsOnboardingCompleted = value; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant value) { this.lastLoginAt = value; }
    public Instant getLastActiveAt() { return lastActiveAt; }
    public void setLastActiveAt(Instant value) { this.lastActiveAt = value; }
    
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public Instant getLifecycleEventAt() { return lifecycleEventAt; }
    public void setLifecycleEventAt(Instant value) { this.lifecycleEventAt = value; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
}
