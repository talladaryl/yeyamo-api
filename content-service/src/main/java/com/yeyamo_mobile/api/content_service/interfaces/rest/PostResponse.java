package com.yeyamo_mobile.api.content_service.interfaces.rest;
import java.time.Instant;import java.util.*;import com.yeyamo_mobile.api.content_service.domain.model.*;
public record PostResponse(UUID id,String authorId,String caption,PostStatus status,PostVisibility visibility,UUID catalogAssetId,PostReferenceType referenceType,String referenceId,List<UUID> mediaIds,Set<String> hashtags,
 String countryCode,UUID adminLevel1Id,UUID adminLevel2Id,UUID cityId,UUID localityId,Double latitude,Double longitude,String languageCode,CulturalTargetType targetType,UUID targetId,Instant createdAt,Instant updatedAt,Instant publishedAt,Instant archivedAt,
 // Non nul des qu'une legende a ete corrigee : c'est ce qui fait apparaitre
 // « Modifie » sous la publication, cote mobile.
 Instant editedAt,
 /** Vrai quand la publication est epinglee sur le profil de son auteur (C6c P3). */
 boolean pinned,
 /** Faux quand l'auteur a ferme les commentaires (C6c X3). */
 boolean commentsEnabled,
 /**
  * Le titre de l'element associe, tel qu'il etait a l'ecriture (C6c L2).
  *
  * <p>Nul pour une publication sans association et pour toutes celles
  * d'avant la migration V16 : le mobile affiche alors le libelle du type
  * seul, jamais une carte vide.</p>
  */
 String referenceTitle,
 long version,
 /**
  * T2-C 2.4 : {@code OUTING} ou {@code EVENT} pour une reference {@code EVENT}.
  *
  * <p>Ajout de champ OPTIONNEL, en fin de record. Nul pour une publication
  * d'avant T2-C : la carte garde alors le libelle d'avant.</p>
  */
 String referenceSubtype,
 /**
  * T2-D 5.2 : l'etat de l'element associe, {@code ACTIVE} ou {@code CANCELLED}.
  *
  * <p>Ajout de champ OPTIONNEL, en fin de record. Nul pour toute publication
  * qu'aucun evenement de cycle de vie n'a touchee -- ce qui vaut ACTIVE pour qui
  * le lit. Quand il vaut {@code CANCELLED}, la carte dit « Evenement annule » et
  * desactive ses actions ; la publication, elle, reste visible.</p>
  */
 String referenceState){
 public static PostResponse from(Post p){return new PostResponse(p.getId(),p.getAuthorId(),p.getCaption(),p.getStatus(),p.getVisibility(),p.getCatalogAssetId(),p.getReferenceType(),p.getReferenceId(),p.getMediaIds(),p.getHashtags(),
  p.getGeography()==null?null:p.getGeography().getCountryCode(),p.getGeography()==null?null:p.getGeography().getAdminLevel1Id(),p.getGeography()==null?null:p.getGeography().getAdminLevel2Id(),p.getGeography()==null?null:p.getGeography().getCityId(),p.getGeography()==null?null:p.getGeography().getLocalityId(),p.getGeography()==null?null:p.getGeography().getLatitude(),p.getGeography()==null?null:p.getGeography().getLongitude(),p.getGeography()==null?null:p.getGeography().getLanguageCode(),p.getTargetType(),p.getTargetId(),p.getCreatedAt(),p.getUpdatedAt(),p.getPublishedAt(),p.getArchivedAt(),p.getEditedAt(),p.pinned(),p.isCommentsEnabled(),p.getReferenceTitle(),p.getVersion(),p.getReferenceSubtype(),p.getReferenceState());}
}
