package com.yeyamo_mobile.api.feed_service.interfaces.rest;

import com.yeyamo_mobile.api.feed_service.application.FeedQueryService;
import com.yeyamo_mobile.api.feed_service.application.PublicFeedItem;
import com.yeyamo_mobile.api.feed_service.application.PublicFeedPage;
import com.yeyamo_mobile.api.feed_service.infrastructure.client.PublicAuthorVisibilityClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public/feed")
@Tag(name = "Public feed")
public class PublicFeedController {
    private final FeedQueryService service;
    /** T2-A, contrôle 1 : ces deux routes repondent sans jeton. */
    private final PublicAuthorVisibilityClient visibility;

    public PublicFeedController(FeedQueryService service, PublicAuthorVisibilityClient visibility) {
        this.service = service;
        this.visibility = visibility;
    }

    @GetMapping
    @Operation(summary = "Get the public, non-personalized feed")
    public PublicFeedPage feed(@RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return onlyPublicAuthors(service.publicFeed(page, size));
    }

    @GetMapping("/users/{userId}/posts")
    @Operation(summary = "Get public posts by author")
    public PublicFeedPage postsByAuthor(@PathVariable String userId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return onlyPublicAuthors(service.publicFeedByAuthor(userId, page, size));
    }

    /**
     * Retire les publications des auteurs qui n'acceptent pas d'etre lus
     * anonymement (T2-A, contrôle de la phase 1).
     *
     * <p>Ces deux routes sont {@code permitAll} : elles repondent sans jeton, y
     * compris depuis un navigateur. Elles rendaient donc les publications d'un
     * compte {@code FOLLOWERS_ONLY} ou {@code PRIVATE} a qui le demandait. Le
     * visiteur etant anonyme, la seule reponse juste est : les comptes
     * {@code PUBLIC}, et eux seuls.</p>
     *
     * <p>{@code hasNext} est conserve tel quel : la pagination porte sur la
     * source, pas sur le filtre, et l'amputer ferait croire a la fin du fil.</p>
     */
    private PublicFeedPage onlyPublicAuthors(PublicFeedPage source) {
        if (source.items().isEmpty()) return source;
        var allowed = visibility.publicAuthors(source.items().stream().map(PublicFeedItem::authorId).toList());
        var kept = source.items().stream().filter(item -> allowed.contains(item.authorId())).toList();
        if (kept.size() == source.items().size()) return source;
        return new PublicFeedPage(source.page(), source.size(), source.hasNext(), kept, source.generatedAt());
    }
}
