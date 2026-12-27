package com.yeyamo_mobile.api.content_service.interfaces.rest;

import com.yeyamo_mobile.api.content_service.application.PostApplicationService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    /**
     * Les identifiants des publications PUBLIEES d'un auteur (P4).
     *
     * <p><strong>Pourquoi cette route existe.</strong> Le profil doit afficher le
     * total des j'aime RECUS. Les j'aime vivent chez interaction-service
     * ({@code interaction_relations}, type {@code LIKE}) ; cette table ne porte
     * PAS l'auteur de la publication -- seulement {@code post_id}. L'auteur, lui,
     * vit ici. Sans cette route, le total exigerait soit une colonne d'auteur
     * dupliquee chez interaction-service, soit un appel par publication.</p>
     *
     * <p><strong>Rien que des identifiants.</strong> Ni legende, ni media, ni
     * auteur : l'appelant connait deja l'auteur, c'est lui qui le demande. Le
     * moins une route interne rend, le moins elle peut fuiter.</p>
     *
     * <p>Protegee par {@code InternalServiceTokenFilter}, qui exige
     * {@code X-Internal-Token} devant tout chemin {@code /internal/**}, et absente
     * des routes de la passerelle.</p>
     */
    @GetMapping("/author/{authorId}/published-ids")
    public AuthorPostIdsResponse publishedIds(@PathVariable String authorId) {
        return new AuthorPostIdsResponse(authorId, posts.publishedPostIdsOf(authorId));
    }

    public record AuthorPostIdsResponse(String authorId, java.util.List<UUID> postIds) {}


    /**
     * Les champs de REFERENCE d'un lot de publications (3b.1 a).
     *
     * <p><strong>Pourquoi cette route existe.</strong> Les migrations V13 et V14
     * de feed-service ont ajoute {@code reference_state} et
     * {@code reference_subtype} a la projection du fil. Un {@code ADD COLUMN}
     * laisse les lignes existantes a NUL, et le consommateur ne remplit la colonne
     * que lorsqu'un NOUVEL evenement arrive : une publication qui n'a pas ete
     * modifiee depuis la migration garde donc NUL indefiniment. C'est le cas de
     * « Concert Daryl », modifiee le 22/12 et jamais depuis, qui affichait
     * « Acceder au groupe » faute de sous-type. feed-service a besoin de relire
     * ces valeurs chez leur proprietaire : c'est ce que fait cette route.</p>
     *
     * <p><strong>Un LOT, et rien que la reference.</strong> Rattraper quelques
     * milliers de publications une par une ferait autant d'appels ; et la reponse
     * ne porte que les champs de reference -- ni legende, ni auteur, ni media.
     * Une projection n'a pas besoin du reste, et le moins une route interne rend,
     * le moins elle peut fuiter.</p>
     *
     * <p>Protegee par {@code InternalServiceTokenFilter}, qui exige
     * {@code X-Internal-Token} devant tout chemin {@code /internal/**}
     * ({@code SecurityConfig:14}), et absente des routes de la passerelle.</p>
     *
     * <p>Une publication absente ou non publiee ne figure pas dans la reponse :
     * l'appelant garde alors ses valeurs, et ne remplace rien par du vide.</p>
     */
    @GetMapping("/references")
    public java.util.List<PostReferenceResponse> references(@RequestParam java.util.List<UUID> postIds) {
        if (postIds == null || postIds.isEmpty()) {
            return java.util.List.of();
        }
        java.util.List<UUID> requested = postIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .limit(MAX_REFERENCES_PER_CALL)
                .toList();
        if (requested.isEmpty()) {
            return java.util.List.of();
        }
        return posts.internalReferences(requested).stream()
                // `getReferenceType` rend une ENUMERATION : son nom, et non elle-meme,
                // pour que le contrat de la route reste une chaine.
                .map(post -> new PostReferenceResponse(post.getId(),
                        post.getReferenceType() == null ? null : post.getReferenceType().name(),
                        post.getReferenceId(), post.getReferenceSubtype(), post.getReferenceState(),
                        post.getReferenceTitle()))
                .toList();
    }

    /** Au-dela, l'appelant pagine : une requete ne doit pas charger toute la table. */
    static final int MAX_REFERENCES_PER_CALL = 200;

    public record PostReferenceResponse(UUID postId, String referenceType, String referenceId,
            String referenceSubtype, String referenceState, String referenceTitle) {}
}
