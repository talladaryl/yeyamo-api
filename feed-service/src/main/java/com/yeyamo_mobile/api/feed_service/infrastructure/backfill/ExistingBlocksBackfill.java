package com.yeyamo_mobile.api.feed_service.infrastructure.backfill;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;

/**
 * Rejoue dans le fil les blocages poses AVANT H1 (AP 1.4).
 *
 * <p><strong>Ce qu'on a constate.</strong> feed-service tient sa propre copie des
 * blocages -- {@code feed_blocked_authors}, migration V12 --, alimentee par
 * l'evenement {@code social.blocked}. Les blocages anterieurs a H1 n'ont jamais
 * produit cet evenement : 55 bloque 5 depuis le 08/12, et la projection du fil ne
 * le sait pas. Le fil de 55 peut donc encore lui servir une publication de 5.</p>
 *
 * <p><strong>Pourquoi un rattrapage, et pas une republication.</strong>
 * Republier {@code social.blocked} depuis user-service notifierait a nouveau, et
 * un evenement passe ne revient pas de lui-meme. Relire l'etat chez son
 * proprietaire par une route interne est le seul chemin qui ne declenche rien
 * d'autre.</p>
 *
 * <p><strong>Ce qu'il ne fait pas.</strong> Il n'EFFACE jamais une ligne : un
 * deblocage se propage par son propre evenement, et supprimer ici effacerait un
 * blocage pose entre-temps. Il n'ecrit que ce qui manque, et une ligne deja
 * presente est laissee telle quelle -- {@code created_at} compris, pour ne pas
 * reecrire une date de blocage par celle du rattrapage.</p>
 *
 * <p><strong>Idempotent.</strong> La marque est ecrite dans la meme transaction
 * que le dernier lot. Et meme rejoue, {@code existsByBlockerIdAndBlockedId} fait
 * que rien n'est insere deux fois -- la contrainte
 * {@code uk_feed_blocked_author} le garantirait de toute facon.</p>
 *
 * <p><strong>Il reessaie seul.</strong> Meme echelle que {@code ExternalIdBackfill}
 * de discovery -- 1, 2, 5, 10 puis 15 minutes --, parce qu'un rattrapage qui
 * attend le prochain REDEMARRAGE n'est pas un rattrapage : c'est la lecon du
 * 27/12.</p>
 *
 * <p>Le journal ne porte qu'un compte et une raison. JAMAIS un couple de blocage :
 * cela dirait qui evite qui.</p>
 */
@Component
public class ExistingBlocksBackfill implements ApplicationRunner {

    /** Change d'identifiant si un nouveau rejeu devient necessaire. */
    static final String RUN_ID = "feed.existing_blocks_backfill.v1";

    /** La taille d'une page : la route interne de user-service accepte jusqu'a 500. */
    static final int PAGE_SIZE = 200;

    /** Au-dela, on s'arrete : une boucle ne doit pas tourner sans fin. */
    static final int MAX_PAGES = 500;

    /** Les attentes entre deux essais, en minutes. */
    static final int[] RETRY_MINUTES = { 1, 2, 5, 10, 15 };

    private static final Logger log = LoggerFactory.getLogger(ExistingBlocksBackfill.class);

    private final FeedProjectionPort projection;
    private final FeedProjectionBackfillRepository marks;
    /** Un seul fil, en DEMON : il ne doit jamais retenir l'arret du service. */
    private final java.util.concurrent.ScheduledExecutorService retries =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "feed-existing-blocks-backfill");
                thread.setDaemon(true);
                return thread;
            });
    private final RestClient users;
    private final String internalToken;

    public ExistingBlocksBackfill(FeedProjectionPort projection, FeedProjectionBackfillRepository marks,
            @Value("${yeyamo.user-service.base-url:http://user-service:8086}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.projection = projection;
        this.marks = marks;
        this.internalToken = internalToken == null ? "" : internalToken.trim();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.users = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        attempt(0);
    }

    /** Un essai, et le suivant s'il a echoue. */
    void attempt(int attempt) {
        try {
            if (marks.existsById(RUN_ID)) {
                return;
            }
            backfillOnce();
            if (!marks.existsById(RUN_ID)) {
                // `backfillOnce` a renonce sans lever -- jeton absent, par exemple.
                scheduleRetry(attempt, "NOT_COMPLETED");
            }
        } catch (RuntimeException failure) {
            scheduleRetry(attempt, failure.getClass().getSimpleName());
        }
    }

    /** L'essai suivant, apres l'attente du palier. Visible pour les tests. */
    void scheduleRetry(int attempt, String reason) {
        int minutes = RETRY_MINUTES[Math.min(attempt, RETRY_MINUTES.length - 1)];
        log.warn("event=FEED_EXISTING_BLOCKS_BACKFILL_RETRY attempt={} inMinutes={} reason={}",
                attempt + 1, minutes, reason);
        retries.schedule(() -> attempt(attempt + 1), minutes, java.util.concurrent.TimeUnit.MINUTES);
    }

    /** Visible pour les tests : le travail, sans le demarrage. */
    @Transactional
    public int backfillOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        if (internalToken.isBlank()) {
            log.warn("event=FEED_EXISTING_BLOCKS_BACKFILL_POSTPONED reason=INTERNAL_TOKEN_ABSENT");
            return 0;
        }
        // Le nombre de couples REJOUES : la projection decide elle-meme d'inserer
        // ou de laisser en place, donc ce compte n'est pas un nombre d'insertions.
        int replayed = 0;
        String afterBlocker = null;
        String afterBlocked = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            Map<?, ?> body = fetchPage(afterBlocker, afterBlocked);
            if (body == null || !(body.get("items") instanceof List<?> rows) || rows.isEmpty()) {
                break;
            }
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> pair)) {
                    continue;
                }
                String blocker = text(pair, "blockerAuthUserId");
                String blocked = text(pair, "blockedAuthUserId");
                if (blocker == null || blocked == null || blocker.equals(blocked)) {
                    continue;
                }
                /*
                 * Le MEME chemin que l'evenement `social.blocked` : la projection
                 * verifie elle-meme l'existence avant d'inserer
                 * ({@code JpaFeedProjectionAdapter}), donc une ligne deja presente
                 * garde sa date de blocage. Ecrire directement dans le depot
                 * dupliquerait cette regle.
                 */
                projection.blockAuthor(blocker, blocked);
                replayed++;
            }
            afterBlocker = text(body, "nextBlocker");
            afterBlocked = text(body, "nextBlocked");
            if (afterBlocker == null || afterBlocked == null) {
                break;
            }
        }
        marks.save(new FeedProjectionBackfillEntity(RUN_ID, replayed, Instant.now()));
        log.info("event=FEED_EXISTING_BLOCKS_BACKFILL_DONE replayed={}", replayed);
        return replayed;
    }

    /** Une page de la route interne de user-service. Visible pour les tests. */
    Map<?, ?> fetchPage(String afterBlocker, String afterBlocked) {
        return users.get()
                .uri(uriBuilder -> {
                    uriBuilder.path("/internal/users/social/blocks");
                    uriBuilder.queryParam("size", PAGE_SIZE);
                    if (afterBlocker != null) {
                        uriBuilder.queryParam("afterBlocker", afterBlocker);
                    }
                    if (afterBlocked != null) {
                        uriBuilder.queryParam("afterBlocked", afterBlocked);
                    }
                    return uriBuilder.build();
                })
                .header("X-Internal-Token", internalToken)
                .retrieve()
                .body(Map.class);
    }

    private static String text(Map<?, ?> entry, String field) {
        Object value = entry.get(field);
        String text = value == null ? null : String.valueOf(value);
        return text == null || text.isBlank() || "null".equals(text) ? null : text;
    }
}
