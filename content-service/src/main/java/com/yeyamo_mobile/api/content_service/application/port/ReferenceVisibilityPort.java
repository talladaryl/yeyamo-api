package com.yeyamo_mobile.api.content_service.application.port;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.domain.model.CulturalTargetType;
import java.util.UUID;
/**
 * Vérifie qu'un élément référencé existe et qu'il est public, et dit son titre.
 *
 * <p>Interface fonctionnelle : {@code requirePublic} reste la SEULE méthode
 * abstraite, pour que les tests continuent de la fournir sous forme de lambda.
 * {@code resolveTitle} est une méthode par défaut (C6c L2) : sans implémentation
 * dédiée, elle vérifie comme avant et ne rend aucun titre — jamais un titre
 * inventé.</p>
 */
public interface ReferenceVisibilityPort {
 void requirePublic(PostReferenceType type,String id);
 /**
  * Le titre de l'élément, lu dans la MÊME réponse que la vérification.
  *
  * @return le titre, ou {@code null} quand ce type n'en expose pas
  */
 default String resolveTitle(PostReferenceType type,String id){requirePublic(type,id);return null;}
 default void requireCultureTarget(CulturalTargetType type,UUID id){requirePublic(PostReferenceType.CULTURE_CONTENT,id.toString());}
 /** Meme chose pour une cible culturelle : un proverbe, une recette (C6c L2). */
 default String resolveCultureTargetTitle(CulturalTargetType type,UUID id){requireCultureTarget(type,id);return null;}
}
