package com.yeyamo_mobile.api.content_service.interfaces.rest;

import com.yeyamo_mobile.api.content_service.application.PostApplicationService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/posts")
public class InternalPostController {
    private final PostApplicationService posts;
    public InternalPostController(PostApplicationService posts) { this.posts = posts; }
    /**
     * Le proprietaire d'une publication, et l'etat de ses commentaires.
     *
     * <p>{@code commentsEnabled} est un AJOUT de champ (C6c X3) : les appelants
     * qui ne lisent que {@code ownerAuthUserId}, comme notification-service, ne
     * changent pas. interaction-service le lit avant d'ecrire un commentaire,
     * parce que la regle appartient a l'auteur de la publication et doit etre
     * appliquee par le serveur, pas par l'interface.</p>
     */
    @GetMapping("/{postId}/owner")
    public PostOwnerResponse owner(@PathVariable UUID postId) {
        var post = posts.internalPost(postId);
        return new PostOwnerResponse(post.getId(), post.getAuthorId(), post.isCommentsEnabled());
    }
    public record PostOwnerResponse(UUID postId, String ownerAuthUserId, boolean commentsEnabled) {}
}
