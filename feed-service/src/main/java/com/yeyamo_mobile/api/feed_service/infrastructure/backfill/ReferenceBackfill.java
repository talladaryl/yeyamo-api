package com.yeyamo_mobile.api.feed_service.infrastructure.backfill;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.feed_service.infrastructure.persistence.FeedPostEntity;
import com.yeyamo_mobile.api.feed_service.infrastructure.persistence.SpringFeedPostRepository;

/**
 * Remplit les champs de reference restes NULS dans la projection du fil (3b.1 a).
 *
 * <p><strong>Le defaut, et pourquoi le consommateur ne l'a pas rattrape.</strong>
 * Les migrations V13 ({@code reference_state}) et V14 ({@code reference_subtype})
 * ont ajoute leurs colonnes. Un {@code ADD COLUMN} laisse les lignes existantes a
 * NUL -- c'est son contrat -- et {@code FeedEventConsumer:100} ne remplit la
 * colonne que lorsqu'un NOUVEL evenement {@code content.post.updated} arrive. Une
 * publication qui n'a pas ete modifiee depuis la migration garde donc NUL
 * indefiniment. En production, « Concert Daryl » porte
 * {@code reference_updated_at = 2026-12-22 13:39:47+00} cote content-service :
 * son dernier evenement est parti quatre jours AVANT que le code qui transporte
 * le sous-type existe. Le mappage du consommateur est juste ; il n'avait
 * simplement rien a mapper.</p>
 *
 * <p><strong>Ce que ce rattrapage fait, et ce qu'il ne fait pas.</strong> Il relit
 * les champs de reference chez leur proprietaire, content-service, par pages de
 * {@value #PAGE_SIZE}. Il ne remplit QUE les valeurs nulles : une valeur deja
 * presente n'est jamais remplacee, parce qu'elle vient d'un evenement plus recent
 * que ce que cette route rendrait. Il ne cree ni ne supprime aucune ligne.</p>
 *
 * <p><strong>Idempotent.</strong> La marque est ecrite dans la meme transaction
 * que le dernier lot : un redemarrage ne rejoue rien. Et meme rejoue, remplir un
 * NUL par la meme valeur ne change rien.</p>
 *
 * <p><strong>Un echec ne bloque pas le demarrage.</strong> content-service peut
 * etre indisponible au moment ou le fil demarre -- c'est meme le cas ordinaire
 * d'un deploiement. {@code run} rattrape tout, et le rattrapage sera retente au
 * prochain demarrage puisque la marque n'aura pas ete ecrite.</p>
 *
 * <p><strong>Journal.</strong> Un compte et un statut, rien d'autre : ni
 * identifiant de publication, ni titre, ni legende.</p>
 */
@Component
public class ReferenceBackfill implements ApplicationRunner {

    /** Change d'identifiant si un nouveau rattrapage devient necessaire. */
    static final String RUN_ID = "feed.reference_backfill.v1";

    /** La taille d'une page : la route interne de content-service en accepte 200. */
    static final int PAGE_SIZE = 200;

    /** Au-dela, on s'arrete : une boucle ne doit pas tourner sans fin. */
    static final int MAX_PAGES = 200;

    private static final Logger log = LoggerFactory.getLogger(ReferenceBackfill.class);

    private final SpringFeedPostRepository posts;
    private final FeedProjectionBackfillRepository marks;
    private final RestClient content;
    private final String internalToken;

    public ReferenceBackfill(SpringFeedPostRepository posts, FeedProjectionBackfillRepository marks,
            @Value("${yeyamo.services.content-url:http://content-service:8090}") String contentUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken) {
        this.posts = posts;
        this.marks = marks;
        this.internalToken = internalToken;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.content = RestClient.builder().baseUrl(contentUrl).requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            backfillOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : sans marque,
            // il sera retente au prochain.
            log.warn("event=FEED_REFERENCE_BACKFILL_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    /** Visible pour les tests : le travail, sans le demarrage. */
    @Transactional
    public int backfillOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        if (internalToken == null || internalToken.isBlank()) {
            // Sans jeton, la route interne refusera : ne pas marquer, et
            // reessayer au prochain demarrage.
            log.warn("event=FEED_REFERENCE_BACKFILL_POSTPONED reason=INTERNAL_TOKEN_ABSENT");
            return 0;
        }
        int filled = 0;
        /*
         * La requete rend TOUJOURS la page 0 : une ligne remplie sort du resultat,
         * donc la page suivante arrive d'elle-meme. Le piege est la ligne qu'on ne
         * PEUT pas remplir -- content-service ne la connait pas, ou elle n'est plus
         * publiee : elle resterait en tete et la boucle relirait la meme page sans
         * fin. On compare donc les identifiants d'un tour a l'autre, et on s'arrete
         * des que le lot ne bouge plus.
         */
        List<UUID> previous = List.of();
        for (int page = 0; page < MAX_PAGES; page++) {
            List<FeedPostEntity> batch = posts.findWithIncompleteReference(PageRequest.of(0, PAGE_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            List<UUID> ids = batch.stream().map(FeedPostEntity::getPostId).toList();
            if (ids.equals(previous)) {
                // Aucun progres possible : ces lignes resteront nulles, et c'est
                // acceptable -- le mobile les lit comme un evenement (D3).
                log.info("event=FEED_REFERENCE_BACKFILL_STALLED remaining={}", ids.size());
                break;
            }
            previous = ids;
            filled += fill(batch);
        }
        marks.save(new FeedProjectionBackfillEntity(RUN_ID, filled, Instant.now()));
        log.info("event=FEED_REFERENCE_BACKFILL_DONE rowsFilled={}", filled);
        return filled;
    }

    /**
     * Un lot, relu chez content-service puis ecrit.
     *
     * @return le nombre de lignes reellement modifiees.
     */
    private int fill(List<FeedPostEntity> batch) {
        Map<String, Reference> references = referencesOf(batch.stream()
                .map(FeedPostEntity::getPostId)
                .filter(Objects::nonNull)
                .toList());
        if (references.isEmpty()) {
            return 0;
        }
        int filled = 0;
        for (FeedPostEntity post : batch) {
            Reference reference = references.get(String.valueOf(post.getPostId()));
            if (reference == null) {
                continue;
            }
            boolean changed = false;
            // SEULEMENT les nuls : une valeur presente vient d'un evenement plus
            // recent que ce que cette route rend.
            if (post.getReferenceSubtype() == null && reference.subtype() != null) {
                post.setReferenceSubtype(reference.subtype());
                changed = true;
            }
            if (post.getReferenceState() == null && reference.state() != null) {
                post.setReferenceState(reference.state());
                changed = true;
            }
            if (changed) {
                posts.save(post);
                filled++;
            }
        }
        return filled;
    }

    /**
     * Les references d'un lot, indexees par identifiant de publication.
     *
     * <p>Visible dans le paquet : {@code FeedProjectionBackfillsReferenceSubtypeTest}
     * la remplace pour eprouver la regle sans reseau. Le constructeur fabrique son
     * propre {@code RestClient} a partir d'une URL, donc rien d'autre ne peut etre
     * substitue.</p>
     */
    Map<String, Reference> referencesOf(List<UUID> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        List<?> rows = content.get()
                .uri(uriBuilder -> {
                    uriBuilder.path("/internal/posts/references");
                    postIds.forEach(id -> uriBuilder.queryParam("postIds", id));
                    return uriBuilder.build();
                })
                .header("X-Internal-Token", internalToken)
                .retrieve()
                .body(List.class);
        if (rows == null) {
            return Map.of();
        }
        Map<String, Reference> references = new LinkedHashMap<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> entry)) {
                continue;
            }
            String postId = text(entry, "postId");
            if (postId == null) {
                continue;
            }
            references.put(postId, new Reference(text(entry, "referenceSubtype"), text(entry, "referenceState")));
        }
        return references;
    }

    private static String text(Map<?, ?> entry, String field) {
        Object value = entry.get(field);
        String text = value == null ? null : String.valueOf(value);
        return text == null || text.isBlank() || "null".equals(text) ? null : text;
    }

    /** Ce que le rattrapage relit : rien d'autre. */
    record Reference(String subtype, String state) {}

    /** Visible pour les tests : les identifiants d'un lot incomplet. */
    List<UUID> incompletePostIds() {
        List<UUID> ids = new ArrayList<>();
        posts.findWithIncompleteReference(PageRequest.of(0, PAGE_SIZE))
                .forEach(post -> ids.add(post.getPostId()));
        return ids;
    }
}
