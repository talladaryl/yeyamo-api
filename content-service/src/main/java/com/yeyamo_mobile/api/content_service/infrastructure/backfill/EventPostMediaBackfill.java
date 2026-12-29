package com.yeyamo_mobile.api.content_service.infrastructure.backfill;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.PostEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringPostRepository;

/**
 * Rattrapage des publications automatiques d'evenement (F1.6).
 *
 * <p><strong>Ce qu'il repare.</strong> Les publications creees AVANT F1.6 ne
 * portent que la couverture : le message de domaine ne transportait pas la
 * galerie, donc content-service ne pouvait pas la connaitre. Rejouer la
 * publication ne sert a rien -- {@code processFeed} s'arrete des que la
 * distribution est a {@code PUBLISHED}, et c'est exactement ce qu'on veut : une
 * publication ne doit jamais etre creee deux fois. Il faut donc completer
 * l'existant.</p>
 *
 * <p><strong>Ce qu'il ne touche PAS.</strong> Ni le texte, ni la visibilite, ni
 * les mots-dieses, et il ne RETIRE aucun media -- {@code Post.addMissingMedia}
 * n'ajoute que ce qui manque. Une publication completee a la main entre-temps
 * n'est pas defaite.</p>
 *
 * <p><strong>Idempotent, et il le reste.</strong> Un second passage ne trouve
 * rien a ajouter et n'ecrit pas. Aucune marque n'est donc necessaire en base :
 * l'etat de la publication est lui-meme la marque.</p>
 *
 * <p><strong>Pourquoi un {@code ApplicationRunner} et non un {@code @Scheduled}.</strong>
 * Le travail est FINI une fois fait. Une tache periodique interrogerait
 * event-service indefiniment pour des publications deja completes -- exactement
 * le genre de charge de fond que F0.3 vient de retirer de cette machine. Il
 * tourne au demarrage, une fois, puis plus jamais.</p>
 *
 * <p><strong>Il ne peut pas empecher le service de demarrer.</strong> Toute
 * erreur est avalee et journalisee : une publication non completee est un defaut
 * d'affichage, pas une panne, et content-service doit servir le fil meme si
 * event-service est injoignable a cet instant.</p>
 *
 * <p>Le journal ne porte que des identifiants et des comptes : jamais un texte de
 * publication, jamais une URL.</p>
 */
@Component
public class EventPostMediaBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EventPostMediaBackfill.class);

    /**
     * Le nombre maximum de publications traitees par demarrage.
     *
     * <p>Un garde-fou, pas une limite attendue : le parc de publications
     * automatiques se compte en dizaines. Il evite qu'une base inattendue fasse
     * du demarrage un travail de plusieurs minutes.</p>
     */
    private static final int MAX_PER_RUN = 500;

    private final EventSocialDistributionRepository distributions;
    private final SpringPostRepository posts;
    private final RestClient events;
    private final String internalToken;
    private final boolean enabled;

    public EventPostMediaBackfill(
            EventSocialDistributionRepository distributions,
            SpringPostRepository posts,
            @Value("${yeyamo.services.event-service.url:http://event-service:8085}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken,
            @Value("${yeyamo.content.event-media-backfill.enabled:true}") boolean enabled) {
        this.distributions = distributions;
        this.posts = posts;
        this.internalToken = internalToken == null ? "" : internalToken.trim();
        this.enabled = enabled;
        /*
         * Les deux delais sont poses, comme partout depuis F0.2 : celui de
         * connexion appartient au client du JDK, celui de lecture a la fabrique.
         * Un event-service lent ne doit pas retarder le demarrage de celui-ci.
         */
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(2))
                        .build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.events = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (!enabled) {
            return;
        }
        if (internalToken.isBlank()) {
            // Sans jeton, la route interne refuserait : inutile d'essayer.
            log.warn("event=EVENT_POST_MEDIA_BACKFILL_SKIPPED reason=NO_INTERNAL_TOKEN");
            return;
        }
        int completed = 0;
        int examined = 0;
        try {
            List<EventSocialDistributionEntity> rows = distributions.findAll();
            for (EventSocialDistributionEntity row : rows) {
                if (examined >= MAX_PER_RUN) {
                    break;
                }
                if (row.getPostId() == null || row.getEventId() == null) {
                    continue;
                }
                examined++;
                if (completeOne(row.getEventId(), row.getPostId())) {
                    completed++;
                }
            }
        } catch (RuntimeException failure) {
            log.warn("event=EVENT_POST_MEDIA_BACKFILL_FAILED reason={}", failure.getClass().getSimpleName());
        }
        log.info("event=EVENT_POST_MEDIA_BACKFILL_DONE examined={} completed={}", examined, completed);
    }

    /**
     * Complete UNE publication, dans sa propre transaction.
     *
     * <p>{@code REQUIRES_NEW} : l'echec d'une publication ne doit pas annuler
     * celles qui viennent d'etre completees.</p>
     *
     * @return vrai si quelque chose a ete ajoute
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected boolean completeOne(UUID eventId, UUID postId) {
        try {
            PostEntity post = posts.findById(postId).orElse(null);
            if (post == null) {
                return false;
            }
            List<UUID> gallery = gallery(eventId);
            if (gallery.isEmpty()) {
                return false;
            }
            List<UUID> current = post.getMediaIds();
            List<UUID> merged = new ArrayList<>(current == null ? List.of() : current);
            boolean changed = false;
            for (UUID mediaId : gallery) {
                if (mediaId != null && !merged.contains(mediaId)) {
                    merged.add(mediaId);
                    changed = true;
                }
            }
            if (!changed) {
                return false;
            }
            post.setMediaIds(merged);
            posts.save(post);
            log.info("event=EVENT_POST_MEDIA_BACKFILLED postId={} added={}", postId, merged.size() - current.size());
            return true;
        } catch (RuntimeException failure) {
            log.warn("event=EVENT_POST_MEDIA_BACKFILL_ONE_FAILED postId={} reason={}",
                    postId, failure.getClass().getSimpleName());
            return false;
        }
    }

    /** La galerie d'un evenement, ou vide si elle est inaccessible. */
    private List<UUID> gallery(UUID eventId) {
        try {
            EventGallery response = events.get()
                    .uri("/internal/events/{id}/media", eventId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(EventGallery.class);
            return response == null || response.mediaIds() == null ? List.of() : response.mediaIds();
        } catch (RuntimeException failure) {
            // Une galerie illisible laisse la publication telle quelle : elle sera
            // completee au prochain demarrage, et rien n'est abime entre-temps.
            return List.of();
        }
    }

    /** Ce que rend {@code GET /internal/events/{id}/media}. */
    public record EventGallery(UUID eventId, List<UUID> mediaIds) {
    }
}
