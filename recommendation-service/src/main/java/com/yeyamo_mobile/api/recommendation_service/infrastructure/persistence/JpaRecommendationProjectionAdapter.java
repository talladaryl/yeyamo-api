package com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence;

import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import com.yeyamo_mobile.api.recommendation_service.application.port.RecommendationProjectionPort;
import com.yeyamo_mobile.api.recommendation_service.domain.*;

@Component
public class JpaRecommendationProjectionAdapter implements RecommendationProjectionPort {
    private final CandidateRepository candidates;
    private final PreferenceRepository preferences;
    private final SignalRepository signals;
    private final PendingPopularityRepository pending;
    private final RecommendationFeedbackRepository feedback;

    public JpaRecommendationProjectionAdapter(CandidateRepository c, PreferenceRepository p,
            SignalRepository s, PendingPopularityRepository x, RecommendationFeedbackRepository feedback) {
        candidates = c; preferences = p; signals = s; pending = x; this.feedback = feedback;
    }

    public void upsertCandidate(Candidate c) {
        CandidateEntity e = candidates.findById(c.sourceId()).orElseGet(CandidateEntity::new);
        double popularity = e.sourceId == null ? c.popularity() : e.popularity;
        PendingPopularityEntity wait = pending.findById(c.sourceId()).orElse(null);
        if (wait != null) { popularity += wait.score; pending.delete(wait); }
        e.sourceId = c.sourceId(); e.targetId = c.targetId(); e.kind = c.kind(); e.title = c.title();
        e.categoryCode = c.categoryCode(); e.regionCode = c.regionCode();
        e.countryCode = c.countryCode(); e.languageCode = c.languageCode();
        e.latitude = c.latitude(); e.longitude = c.longitude(); e.popularity = Math.max(0, popularity);
        e.active = c.active(); e.publishedAt = c.publishedAt(); e.updatedAt = c.updatedAt();
        e.price = c.price(); e.currencyCode = c.currencyCode(); e.imageMediaId = c.imageMediaId();
        e.locationLabel = c.locationLabel(); e.startsAt = c.startsAt(); e.endsAt = c.endsAt();
        candidates.save(e);
    }

    public void adjustPopularity(String id, double delta) {
        if (candidates.adjust(id, delta, Instant.now()) == 0) {
            PendingPopularityEntity e = pending.findById(id).orElseGet(() -> {
                var n = new PendingPopularityEntity(); n.sourceId = id; return n;
            });
            e.score = Math.max(0, e.score + delta); e.updatedAt = Instant.now(); pending.save(e);
        }
    }

    public void adjustSignal(String user, String source, double delta) {
        SignalId id = new SignalId(user, source);
        SignalEntity e = signals.findById(id).orElseGet(() -> {
            var n = new SignalEntity(); n.id = id; return n;
        });
        e.weight = Math.max(0, e.weight + delta); e.lastInteractionAt = Instant.now(); signals.save(e);
    }

    public void updatePreference(String user, String region, String language, boolean location) {
        PreferenceEntity e = preferences.findById(user).orElseGet(PreferenceEntity::new);
        e.userId = user; e.preferredRegion = region; e.language = language;
        e.locationSharingEnabled = location; e.updatedAt = Instant.now(); preferences.save(e);
    }

    public void updateCountryPreferences(String user, String countryCode,
            Set<String> contentCountries, Set<String> contentLanguages) {
        PreferenceEntity e = preferences.findById(user).orElseGet(PreferenceEntity::new);
        e.userId = user;
        if (countryCode != null) e.countryCode = countryCode.trim().toUpperCase(Locale.ROOT);
        if (contentCountries != null) e.contentCountries = normalize(contentCountries, true);
        if (contentLanguages != null) e.contentLanguages = normalize(contentLanguages, false);
        e.updatedAt = Instant.now();
        preferences.save(e);
    }

    public void updateInterests(String user, Set<String> interestCodes) {
        PreferenceEntity e = preferences.findById(user).orElseGet(PreferenceEntity::new);
        e.userId = user;
        e.interestCodes = normalize(interestCodes == null ? Set.of() : interestCodes, false).stream()
                .map(value -> value.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        e.updatedAt = Instant.now();
        preferences.save(e);
    }

    public void upsertFeedback(String user, String targetType, String targetId, String feedbackType) {
        RecommendationFeedbackEntity entity = feedback.findByUserIdAndTargetTypeAndTargetId(user, targetType, targetId)
                .orElseGet(() -> new RecommendationFeedbackEntity(user, targetType, targetId, feedbackType));
        entity.feedbackType = feedbackType;
        entity.updatedAt = Instant.now();
        feedback.save(entity);
    }

    public void removeFeedback(String user, String targetType, String targetId) {
        feedback.findByUserIdAndTargetTypeAndTargetId(user, targetType, targetId).ifPresent(feedback::delete);
    }

    public Map<FeedbackTarget, String> feedbackFor(String user, Collection<FeedbackTarget> targets) {
        if (targets == null || targets.isEmpty()) return Map.of();
        Set<String> ids = targets.stream().map(FeedbackTarget::targetId).collect(java.util.stream.Collectors.toSet());
        Set<FeedbackTarget> requested = Set.copyOf(targets);
        Map<FeedbackTarget, String> result = new HashMap<>();
        feedback.findByUserIdAndTargetIdIn(user, ids).forEach(entity -> {
            FeedbackTarget target = new FeedbackTarget(entity.targetType, entity.targetId);
            if (requested.contains(target)) result.put(target, entity.feedbackType);
        });
        return Map.copyOf(result);
    }

    public List<Candidate> candidatesForTargetId(String targetId) {
        return candidates.findByTargetId(targetId).stream().map(this::domain).toList();
    }

    public List<Candidate> activeCandidates(int limit) {
        return candidates.findByActiveTrueOrderByPopularityDescPublishedAtDesc(PageRequest.of(0, limit))
                .stream().map(this::domain).toList();
    }

    /**
     * Le profil de recommandation d'un compte (3b.1 f).
     *
     * <p><strong>La cause des 500.</strong> {@code PreferenceEntity} porte TROIS
     * {@code @ElementCollection} -- {@code contentCountries},
     * {@code contentLanguages} et {@code interestCodes} -- et
     * {@code @ElementCollection} est {@code LAZY} par defaut. Cette methode n'avait
     * aucune transaction : l'entite rendue par {@code preferences.findById} etait
     * donc DETACHEE des que la transaction du depot se fermait, et la premiere
     * lecture d'une de ces collections levait
     * {@code LazyInitializationException}, rendue 500.</p>
     *
     * <p><strong>Pourquoi cela ne touchait pas tout le monde.</strong> La branche
     * {@code p == null} rend {@code Set.of()} sans jamais toucher aux collections :
     * un compte SANS ligne de preference recevait donc ses recommandations
     * normalement. Seuls les comptes qui en ont une -- ceux passes par le choix des
     * centres d'interet -- declenchaient le defaut. C'est ce qui le rendait
     * intermittent a la lecture des journaux.</p>
     *
     * <p><strong>Ce n'est PAS la NPE de H1.</strong> Celle-la venait de
     * {@code ExceptionTranslationFilter}, dans la chaine de securite, et se
     * declenchait avant d'atteindre le controleur. Ici le controleur est atteint,
     * l'authentification est bonne, et la rupture est a la lecture de la base.</p>
     *
     * <p>{@code readOnly} : cette methode ne fait que lire, et le dire evite a
     * Hibernate de garder un instantane pour la detection de modifications.</p>
     */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public RecommendationProfile profile(String user) {
        PreferenceEntity p = preferences.findById(user).orElse(null);
        Map<String, Double> affinities = new HashMap<>();
        candidates.affinities(user).forEach(row -> affinities.put(String.valueOf(row[0]), ((Number) row[1]).doubleValue()));
        Set<String> seen = new HashSet<>();
        signals.findByIdUserId(user).stream().filter(s -> s.weight > 0).forEach(s -> seen.add(s.id.sourceId));
        return new RecommendationProfile(user, p == null ? null : p.preferredRegion,
                p == null ? null : p.countryCode,
                p == null ? Set.of() : p.contentCountries,
                p == null ? Set.of() : p.contentLanguages,
                p == null ? Set.of() : p.interestCodes,
                p != null && p.locationSharingEnabled, affinities, seen);
    }

    private Candidate domain(CandidateEntity e) {
        return new Candidate(e.sourceId, e.targetId, e.kind, e.title, e.categoryCode, e.regionCode,
                e.countryCode, e.languageCode, e.latitude, e.longitude, e.popularity, e.active,
                e.publishedAt, e.updatedAt, e.price, e.currencyCode, e.imageMediaId,
                e.locationLabel, e.startsAt, e.endsAt);
    }

    private Set<String> normalize(Set<String> values, boolean uppercase) {
        Set<String> normalized = new LinkedHashSet<>();
        values.stream().filter(Objects::nonNull).map(String::trim).filter(v -> !v.isEmpty())
                .map(v -> uppercase ? v.toUpperCase(Locale.ROOT) : v).forEach(normalized::add);
        return normalized;
    }
}
