package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.domain.model.PostStatus;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;

/**
 * L'ordre du profil : les epinglees d'abord (C6c P3), execute contre une vraie
 * base.
 *
 * <p>Pourquoi un test JPA et non un test unitaire. L'ordre vient du
 * {@code order by case when p.pinnedAt is null ...} de
 * {@code SpringPostRepository} : un depot en memoire ne prouverait que le tri
 * du test lui-meme. Et c'est exactement la forme de requete qui a casse en C7
 * E1 cote partner-service, d'ou l'interet de l'executer.</p>
 */
@DataJpaTest
@Import(JpaPostRepositoryAdapter.class)
class PinnedOrderingJpaTest {

    private static final String AUTHOR = "author-pinned";

    @Autowired
    private SpringPostRepository posts;

    @Autowired
    private JpaPostRepositoryAdapter adapter;

    @Test
    @DisplayName("Profil public : epinglees d'abord, de la plus recemment epinglee a la plus ancienne")
    void pinnedPostsComeFirstOnThePublicProfile() {
        Instant now = Instant.now();
        UUID oldest = publish(now.minus(10, ChronoUnit.DAYS), null);
        UUID newest = publish(now.minus(1, ChronoUnit.DAYS), null);
        UUID pinnedEarlier = publish(now.minus(20, ChronoUnit.DAYS), now.minus(2, ChronoUnit.HOURS));
        UUID pinnedLater = publish(now.minus(30, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS));

        List<UUID> order = adapter.findPublishedByAuthor(AUTHOR, 50).stream()
                .map(post -> post.getId()).toList();

        // Les deux epinglees passent devant, la derniere epinglee en tete, puis
        // les autres dans l'ordre d'avant : la plus recemment publiee d'abord.
        assertThat(order).containsExactly(pinnedLater, pinnedEarlier, newest, oldest);
    }

    @Test
    @DisplayName("Liste privee : meme regle, epinglees d'abord")
    void pinnedPostsComeFirstOnTheAuthorOwnList() {
        Instant now = Instant.now();
        UUID plain = publish(now.minus(1, ChronoUnit.DAYS), null);
        UUID pinned = publish(now.minus(9, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS));

        List<UUID> order = posts.findByAuthorPinnedFirst(AUTHOR, PostStatus.DELETED, PageRequest.of(0, 50))
                .stream().map(PostEntity::getId).toList();

        assertThat(order).containsExactly(pinned, plain);
    }

    @Test
    @DisplayName("Le compteur d'epingles ne compte que celles de cet auteur")
    void thePinCounterIsScopedToTheAuthor() {
        Instant now = Instant.now();
        publish(now, now);
        publish(now, now);
        publish(now, null);

        assertThat(posts.countByAuthorIdAndPinnedAtIsNotNull(AUTHOR)).isEqualTo(2);
        assertThat(posts.countByAuthorIdAndPinnedAtIsNotNull("quelqu-un-dautre")).isZero();
    }

    private UUID publish(Instant publishedAt, Instant pinnedAt) {
        PostEntity entity = new PostEntity();
        entity.setId(UUID.randomUUID());
        entity.setAuthorId(AUTHOR);
        entity.setCaption("Publication");
        entity.setStatus(PostStatus.PUBLISHED);
        entity.setVisibility(PostVisibility.PUBLIC);
        entity.setReferenceType(PostReferenceType.NONE);
        entity.setMediaIds(new ArrayList<>());
        entity.setHashtags(new LinkedHashSet<>());
        // country_code est non nul : l'embarque doit etre renseigne.
        entity.setGeography(new com.yeyamo_mobile.shared.geography.GeographicFields("CM"));
        entity.setCreatedAt(publishedAt);
        entity.setUpdatedAt(publishedAt);
        entity.setPublishedAt(publishedAt);
        entity.setPinnedAt(pinnedAt);
        return posts.saveAndFlush(entity).getId();
    }
}
