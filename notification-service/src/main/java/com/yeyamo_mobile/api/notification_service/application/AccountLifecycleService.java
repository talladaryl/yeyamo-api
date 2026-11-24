package com.yeyamo_mobile.api.notification_service.application;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.ReengagementStateRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringDevicePushTokenRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringNotificationRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringPreferenceRepository;

/**
 * La suppression de compte, cote notifications.
 *
 * <p>Ce service est le seul ou le masquage <strong>detruit</strong> quelque
 * chose des la demande : les jetons de notification poussee partent a
 * {@code user.deletion_requested}, parce que le §2 des regles fonctionnelles
 * l'exige -- un compte desactive ne doit plus recevoir de notification sur
 * l'appareil, tout de suite. C'est assume et reversible : l'application
 * reenregistre son jeton a la prochaine connexion, ce qui couvre la
 * reactivation.</p>
 *
 * <p>A l'effacement partent aussi les preferences, les notifications recues et
 * l'etat des relances. Rien n'est conserve : une notification n'appartient qu'a
 * son destinataire.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final SpringDevicePushTokenRepository pushTokens;
    private final SpringPreferenceRepository preferences;
    private final SpringNotificationRepository notifications;
    private final ReengagementStateRepository reengagement;

    public AccountLifecycleService(SpringDevicePushTokenRepository pushTokens,
            SpringPreferenceRepository preferences, SpringNotificationRepository notifications,
            ReengagementStateRepository reengagement) {
        this.pushTokens = Objects.requireNonNull(pushTokens, "SpringDevicePushTokenRepository est requis");
        this.preferences = preferences;
        this.notifications = notifications;
        this.reengagement = reengagement;
    }

    /**
     * Suppression demandee : les jetons poussee partent immediatement.
     *
     * <p>Idempotent : un {@code delete ... where} sur un ensemble vide ne fait
     * rien.</p>
     *
     * @return le nombre de jetons retires
     */
    @Transactional
    public int revokePushTokens(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int removed = pushTokens.deleteByUserId(userId);
        log.info("event=NOTIFICATION_PUSH_TOKENS_REVOKED userId={} tokens={}", userId, removed);
        return removed;
    }

    /**
     * Suppression annulee : rien a restaurer.
     *
     * <p>Les jetons ne sont pas recrees ici, et c'est voulu : un jeton poussee
     * appartient a un appareil, pas a une base. L'application en reenregistre
     * un a la connexion, par {@code synchronizePushToken}.</p>
     */
    @Transactional
    public void cancelDeletion(String userId) {
        log.info("event=NOTIFICATION_DELETION_CANCELLED userId={} action=NONE_PUSH_TOKEN_REREGISTERED_AT_LOGIN",
                userId);
    }

    /**
     * Effacement : preferences, notifications et etat des relances.
     *
     * @return le nombre de notifications supprimees
     */
    @Transactional
    public int erase(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int tokens = pushTokens.deleteByUserId(userId);
        int prefs = preferences.deleteByUserId(userId);
        int received = notifications.deleteByRecipientId(userId);
        int digests = reengagement.deleteByUserId(userId);
        log.info("event=NOTIFICATION_ACCOUNT_ERASED userId={} tokens={} preferences={} notifications={} digests={}",
                userId, tokens, prefs, received, digests);
        return received;
    }
}
