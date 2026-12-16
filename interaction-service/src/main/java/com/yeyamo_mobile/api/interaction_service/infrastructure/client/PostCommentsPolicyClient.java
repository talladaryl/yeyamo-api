package com.yeyamo_mobile.api.interaction_service.infrastructure.client;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.interaction_service.application.InteractionException;

/**
 * L'etat des commentaires d'une publication, lu chez content-service (C6c X3).
 *
 * <p>Pourquoi un appel et non une projection. interaction-service ne consomme
 * aucun evenement de content-service : lui en faire consommer demanderait une
 * table, une migration et un consommateur, pour une information qui tient en un
 * booleen. L'endpoint interne {@code /internal/posts/{id}/owner} existe deja et
 * porte desormais {@code commentsEnabled} ; notification-service l'appelle de la
 * meme facon.</p>
 *
 * <p>Pourquoi un refus quand l'appel echoue. La regle appartient a l'auteur de la
 * publication, et laisser passer un commentaire parce que la verification est
 * indisponible reviendrait a lui desobeir en silence. Le cout de ce choix est
 * faible : sans content-service, le mobile ne peut meme pas AFFICHER la
 * publication, donc personne n'est en train de la commenter.</p>
 */
@Component
public class PostCommentsPolicyClient {
    private final RestClient content;
    private final String internalToken;

    public PostCommentsPolicyClient(RestClient.Builder builder,
            @Value("${yeyamo.services.content.url:http://content-service:8090}") String contentUrl,
            @Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String internalToken) {
        this.content = builder.baseUrl(contentUrl).build();
        this.internalToken = internalToken;
    }

    /**
     * Refuse l'ecriture d'un commentaire si l'auteur les a fermes.
     *
     * @throws InteractionException {@code COMMENTS_DISABLED} (403) si les
     *         commentaires sont fermes, {@code POST_NOT_FOUND} (404) si la
     *         publication n'existe pas, {@code COMMENTS_STATE_UNAVAILABLE} (503)
     *         si l'etat n'a pas pu etre lu.
     */
    public void requireCommentsOpen(UUID postId) {
        if (internalToken == null || internalToken.isBlank()) {
            throw new InteractionException("COMMENTS_STATE_UNAVAILABLE",
                    "Les commentaires sont momentanément indisponibles");
        }
        PostCommentsState state;
        try {
            state = content.get().uri("/internal/posts/{id}/owner", postId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .onStatus(status -> status.value() == 404, (request, response) -> {
                        throw new InteractionException("POST_NOT_FOUND", "Publication introuvable");
                    })
                    .onStatus(org.springframework.http.HttpStatusCode::isError, (request, response) -> {
                        throw new InteractionException("COMMENTS_STATE_UNAVAILABLE",
                                "Les commentaires sont momentanément indisponibles");
                    })
                    .body(PostCommentsState.class);
        } catch (InteractionException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new InteractionException("COMMENTS_STATE_UNAVAILABLE",
                    "Les commentaires sont momentanément indisponibles");
        }
        if (state == null) {
            throw new InteractionException("COMMENTS_STATE_UNAVAILABLE",
                    "Les commentaires sont momentanément indisponibles");
        }
        // FALSE explicitement : un champ absent n'est pas une fermeture.
        if (Boolean.FALSE.equals(state.commentsEnabled())) {
            throw new InteractionException("COMMENTS_DISABLED",
                    "Les commentaires sont désactivés sur cette publication");
        }
    }

    /**
     * Les champs lus de la reponse interne.
     *
     * <p>{@code commentsEnabled} est un {@code Boolean} et non un {@code boolean} :
     * absent du JSON, il vaut {@code null}, ce qui veut dire « cette version de
     * content-service ne connait pas encore la regle », donc commentaires ouverts
     * -- le comportement d'avant X3. Un {@code boolean} primitif aurait valu faux
     * et aurait ferme TOUS les commentaires de la plateforme le temps que les deux
     * services soient deployes.</p>
     */
    private record PostCommentsState(UUID postId, String ownerAuthUserId, Boolean commentsEnabled) {}
}
