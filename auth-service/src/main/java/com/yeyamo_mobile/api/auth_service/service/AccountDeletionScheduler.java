package com.yeyamo_mobile.api.auth_service.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * L'effacement a l'echeance.
 *
 * <p>Meme forme que {@code StoryExpirationScheduler} de content-service :
 * {@code @Scheduled} plus {@code @ConditionalOnProperty}, pour qu'un
 * environnement puisse couper la tache sans toucher au code. Le verrouillage
 * est porte par la requete ({@code UserRepository.findDueForDeletion}, en
 * {@code FOR UPDATE SKIP LOCKED}), pas par l'ordonnanceur : plusieurs
 * instances peuvent tourner.</p>
 *
 * <p>Chaque compte est efface dans sa propre transaction, par
 * {@link AccountDeletionService#purge(Long)} : un compte en echec n'empeche
 * pas les suivants, et un compte deja efface est ignore.</p>
 */
@Component
@ConditionalOnProperty(name = "yeyamo.account-deletion.purge-enabled", havingValue = "true", matchIfMissing = true)
public class AccountDeletionScheduler {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionScheduler.class);

    private final AccountDeletionService deletion;
    private final AccountDeletionProperties properties;

    public AccountDeletionScheduler(AccountDeletionService deletion, AccountDeletionProperties properties) {
        this.deletion = deletion;
        this.properties = properties;
    }

    @Scheduled(cron = "${yeyamo.account-deletion.purge-cron:0 15 3 * * *}")
    public void purgeDueAccounts() {
        List<Long> due;
        try {
            due = deletion.dueAccountIds(properties.purgeBatchSize());
        } catch (RuntimeException exception) {
            log.error("Unable to list accounts due for deletion", exception);
            return;
        }
        if (due.isEmpty()) return;

        int erased = 0;
        for (Long userId : due) {
            try {
                if (deletion.purge(userId)) erased += 1;
            } catch (RuntimeException exception) {
                // L'identifiant seul dans le journal : aucune donnee personnelle.
                log.error("Account deletion failed. userId={}", userId, exception);
            }
        }
        log.info("event=ACCOUNT_DELETION_PURGE_RUN due={} erased={}", due.size(), erased);
    }
}
