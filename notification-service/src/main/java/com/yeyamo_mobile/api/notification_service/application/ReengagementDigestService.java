package com.yeyamo_mobile.api.notification_service.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.notification_service.domain.EmailPolicy;
import com.yeyamo_mobile.api.notification_service.infrastructure.messaging.UserActivityClient;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Le resume hebdomadaire, et lui seul (AP 3.2).
 *
 * <p><strong>Les cinq conditions, toutes verifiees ici.</strong></p>
 * <ol>
 *   <li>Sept jours sans activite : {@code UserActivityClient.inactive} ne rend que
 *       les comptes dont la derniere activite precede {@code maintenant - 7 jours}.</li>
 *   <li>Il existe des notifications non lues :
 *       {@code countMeaningfulUnread} doit rendre un total strictement positif,
 *       sinon rien ne part. Compte AVANT de prendre le droit d'envoyer, pour ne pas
 *       bruler une semaine de repos sur un resume vide.</li>
 *   <li>Au plus un par sept jours : le delai de repos, applique par la condition
 *       {@code lastSentAt < maintenant - 7 jours} de {@code ReengagementStateRepository.claim}.</li>
 *   <li>A 10:00, heure de Douala : {@code @Scheduled(cron = ..., zone = "Africa/Douala")}.
 *       C'etait auparavant un {@code fixedDelay} de six heures, qui envoyait donc
 *       a n'importe quelle heure du jour ou de la nuit selon le dernier
 *       redemarrage.</li>
 *   <li>Desactivable dans Parametres &gt; Notifications :
 *       {@code weekly_digest_enabled}, un interrupteur propre, pour que refuser le
 *       resume n'oblige pas a couper aussi la confirmation d'une reservation.</li>
 * </ol>
 *
 * <p><strong>Deux instances.</strong> Le droit d'envoyer se prend par une
 * ecriture conditionnelle, pas par une lecture suivie d'une ecriture : voir
 * {@link ReengagementStateRepository#claim}. Et comme {@link #process} est
 * transactionnelle, un echec de creation annule aussi la prise du droit -- la
 * personne reste donc eligible la fois suivante.</p>
 */
@Service
public class ReengagementDigestService {

    private final UserActivityClient activity;
    private final SpringNotificationRepository notifications;
    private final SpringPreferenceRepository preferences;
    private final ReengagementStateRepository states;
    private final NotificationApplicationService service;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final int inactiveDays;
    private final int cooldownDays;

    public ReengagementDigestService(UserActivityClient a, SpringNotificationRepository n,
            SpringPreferenceRepository p, ReengagementStateRepository s,
            NotificationApplicationService service, ObjectMapper mapper,
            @Value("${yeyamo.reengagement.enabled:false}") boolean enabled,
            @Value("${yeyamo.reengagement.inactive-days:7}") int inactiveDays,
            @Value("${yeyamo.reengagement.cooldown-days:7}") int cooldownDays) {
        activity = a;
        notifications = n;
        preferences = p;
        states = s;
        this.service = service;
        this.mapper = mapper;
        this.enabled = enabled;
        this.inactiveDays = Math.max(1, inactiveDays);
        this.cooldownDays = Math.max(1, cooldownDays);
    }

    /**
     * Une fois par jour a 10:00, heure de Douala.
     *
     * <p>Le balayage est quotidien et le delai de repos hebdomadaire : une
     * personne devenue eligible un mardi recoit son resume le mercredi matin, pas
     * a 03:00 un dimanche. {@code zone} est explicite -- le serveur tourne en UTC,
     * et sans elle 10:00 serait 11:00 a Douala.</p>
     */
    @Scheduled(cron = "${yeyamo.reengagement.cron:0 0 10 * * *}", zone = "Africa/Douala")
    public void scan() {
        if (!enabled) return;
        Instant now = Instant.now();
        for (String user : activity.inactive(now.minus(inactiveDays, ChronoUnit.DAYS), 500)) {
            process(user, now);
        }
    }

    @Transactional
    public void process(String user, Instant now) {
        PreferenceEntity pref = preferences.findById(user).orElse(null);
        if (pref == null || !pref.isEmailEnabled() || pref.getEmailAddress() == null) return;
        // AP 3.2 : l'interrupteur dedie, dans Parametres > Notifications.
        if (!pref.isWeeklyDigestEnabled()) return;

        ReengagementStateEntity state = states.findById(user).orElse(null);
        Instant after = state == null ? now.minus(inactiveDays, ChronoUnit.DAYS) : state.getLastSentAt();

        /*
         * On COMPTE avant de prendre le droit d'envoyer. L'inverse bruleraient une
         * semaine de repos pour un resume qui n'a rien a dire.
         */
        List<Object[]> rows = notifications.countMeaningfulUnread(user, after);
        long total = rows.stream().mapToLong(r -> ((Number) r[1]).longValue()).sum();
        if (total == 0) return;

        /*
         * Le droit d'envoyer, pris par une ecriture conditionnelle. Deux instances
         * peuvent arriver ici ensemble ; une seule obtient 1.
         */
        boolean claimed = state == null
                ? states.claimFirst(user, now) == 1
                : states.claim(user, now, now.minus(cooldownDays, ChronoUnit.DAYS)) == 1;
        if (!claimed) return;

        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("total", Long.toString(total));
        vars.put("summary", summary(rows, false));
        vars.put("summaryEn", summary(rows, true));
        UUID eventId = UUID.nameUUIDFromBytes(
                ("reengagement:" + user + ":" + after).getBytes(StandardCharsets.UTF_8));
        try {
            service.create(new NotificationIntent(eventId, EmailPolicy.WEEKLY_DIGEST, user,
                    pref.getEmailAddress(), vars,
                    mapper.writeValueAsString(Map.of("type", EmailPolicy.WEEKLY_DIGEST, "count", total))));
        } catch (Exception e) {
            throw new IllegalStateException("REENGAGEMENT_DIGEST_CREATE_FAILED", e);
        }
    }

    private String summary(List<Object[]> rows, boolean english) {
        return rows.stream().map(r -> r[1] + " " + label(String.valueOf(r[0]), english)).sorted()
                .reduce((a, b) -> a + ", " + b).orElse("");
    }

    private String label(String type, boolean english) {
        if (english) return switch (type) {
            case "interaction.like.added" -> "likes";
            case "interaction.comment.created" -> "replies";
            case "social.followed" -> "new followers";
            case "messaging.message.sent" -> "new messages";
            default -> "new activities";
        };
        return switch (type) {
            case "interaction.like.added" -> "mentions J’aime";
            case "interaction.comment.created" -> "réponses";
            case "social.followed" -> "nouveaux abonnés";
            case "messaging.message.sent" -> "nouveaux messages";
            default -> "nouvelles activités";
        };
    }
}
