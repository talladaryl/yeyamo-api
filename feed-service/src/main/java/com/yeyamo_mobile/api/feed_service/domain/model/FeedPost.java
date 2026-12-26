package com.yeyamo_mobile.api.feed_service.domain.model;
import java.time.Instant;import java.util.*;
public record FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String cityId,String languageCode,Double latitude,Double longitude,Instant publishedAt,Instant updatedAt,
 /** Non nul des que la legende a ete corrigee par son auteur. */
 Instant editedAt,
 /**
  * Le titre de l'element associe, fige a l'ecriture par content-service (C6 0.3).
  *
  * <p>Nul pour toute publication projetee avant la migration V11, et pour toute
  * publication sans association : la carte se replie alors sur le libelle du
  * type. Le fil ne relit jamais le titre chez le proprietaire de l'element.</p>
  */
 String referenceTitle,
 /**
  * T2-D 5.2 : l'etat de l'element associe, {@code ACTIVE} ou {@code CANCELLED}.
  *
  * <p>Nul pour toute publication projetee avant la migration V13, et pour toute
  * publication qu'aucun evenement de cycle de vie n'a touchee -- ce qui vaut
  * actif pour qui le lit. {@code CANCELLED} fait dire « Evenement annule » a la
  * carte et desactive ses actions ; la publication, elle, reste visible.</p>
  */
 String referenceState,
 /**
  * H2 2.3 : le sous-type de l'element associe, {@code OUTING} ou {@code EVENT}.
  *
  * <p>Une sortie et un evenement partagent le meme {@code referenceType} : c'est
  * ce champ qui les distingue, et qui decide du bouton de la carte -- « Acceder
  * au groupe » pour une sortie, « Voir l'evenement » pour un evenement, qui n'a
  * pas de groupe en V1 (decision T2-C).</p>
  *
  * <p>Nul pour toute publication projetee avant la migration V14 : la carte garde
  * alors le libelle d'avant, et reprendra le bon a la prochaine mise a jour de la
  * publication.</p>
  */
 String referenceSubtype){
 /** La forme d'avant H2 2.3 : meme publication, sans sous-type d'association. */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String cityId,String languageCode,Double latitude,Double longitude,Instant publishedAt,Instant updatedAt,Instant editedAt,String referenceTitle,String referenceState){
  this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,cityId,languageCode,latitude,longitude,publishedAt,updatedAt,editedAt,referenceTitle,referenceState,null);}
 /** La forme d'avant T2-D 5.2 : meme publication, sans etat d'association. */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String cityId,String languageCode,Double latitude,Double longitude,Instant publishedAt,Instant updatedAt,Instant editedAt,String referenceTitle){
  this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,cityId,languageCode,latitude,longitude,publishedAt,updatedAt,editedAt,referenceTitle,null);}
 public FeedPost{if(postId==null)throw new IllegalArgumentException("postId is required");if(authorId==null||authorId.isBlank())throw new IllegalArgumentException("authorId is required");if((latitude==null)!=(longitude==null))throw new IllegalArgumentException("coordinates must be supplied together");referenceType=referenceType==null?"NONE":referenceType;countryCode=countryCode==null?null:countryCode.trim().toUpperCase(Locale.ROOT);cityId=cityId==null?null:cityId.trim();languageCode=languageCode==null?null:languageCode.trim();mediaIds=mediaIds==null?List.of():List.copyOf(mediaIds);hashtags=hashtags==null?List.of():List.copyOf(hashtags);referenceTitle=referenceTitle==null||referenceTitle.isBlank()?null:(referenceTitle.length()<=200?referenceTitle:referenceTitle.substring(0,200));referenceSubtype=referenceSubtype==null||referenceSubtype.isBlank()?null:referenceSubtype.trim().toUpperCase(Locale.ROOT);}
 /** La forme d'avant C6 0.3 : meme publication, sans titre d'association. */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String cityId,String languageCode,Double latitude,Double longitude,Instant publishedAt,Instant updatedAt,Instant editedAt){this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,cityId,languageCode,latitude,longitude,publishedAt,updatedAt,editedAt,null);}
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String languageCode,Instant publishedAt,Instant updatedAt){this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,null,languageCode,null,null,publishedAt,updatedAt,null);}
 /** Meme forme, avec la date de correction de la legende. */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String languageCode,Instant publishedAt,Instant updatedAt,Instant editedAt){this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,null,languageCode,null,null,publishedAt,updatedAt,editedAt);}
 /**
  * La forme que consomme le projecteur d'evenements, titre ET etat compris
  * (T2-D 5.2).
  */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String languageCode,Instant publishedAt,Instant updatedAt,Instant editedAt,String referenceTitle,String referenceState){
  this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,null,languageCode,null,null,publishedAt,updatedAt,editedAt,referenceTitle,referenceState,null);}
 /**
  * La forme que consomme le projecteur d'evenements, sous-type compris (H2 2.3).
  */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String languageCode,Instant publishedAt,Instant updatedAt,Instant editedAt,String referenceTitle,String referenceState,String referenceSubtype){
  this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,null,languageCode,null,null,publishedAt,updatedAt,editedAt,referenceTitle,referenceState,referenceSubtype);}
 /** La meme forme, sans l'etat : conservee pour les appels d'avant T2-D 5.2. */
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,String countryCode,String languageCode,Instant publishedAt,Instant updatedAt,Instant editedAt,String referenceTitle){this(postId,authorId,caption,visibility,status,catalogAssetId,referenceType,referenceId,mediaIds,hashtags,countryCode,null,languageCode,null,null,publishedAt,updatedAt,editedAt,referenceTitle);}
 public FeedPost(UUID postId,String authorId,String caption,String visibility,String status,UUID catalogAssetId,List<UUID>mediaIds,List<String>hashtags,Instant publishedAt,Instant updatedAt){this(postId,authorId,caption,visibility,status,catalogAssetId,catalogAssetId==null?"NONE":"PLACE",catalogAssetId==null?null:catalogAssetId.toString(),mediaIds,hashtags,null,null,null,null,null,publishedAt,updatedAt,null);}
 public boolean available(){return "PUBLISHED".equals(status)&&"PUBLIC".equals(visibility)&&publishedAt!=null;}
}
