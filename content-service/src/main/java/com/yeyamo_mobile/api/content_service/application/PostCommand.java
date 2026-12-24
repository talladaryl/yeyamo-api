package com.yeyamo_mobile.api.content_service.application;
import java.util.*;import com.yeyamo_mobile.api.content_service.domain.model.*;
public record PostCommand(String caption,PostVisibility visibility,UUID catalogAssetId,List<UUID> mediaIds,Set<String> hashtags,PostReferenceType referenceType,String referenceId,
 String countryCode,UUID adminLevel1Id,UUID adminLevel2Id,UUID cityId,UUID localityId,Double latitude,Double longitude,String languageCode,CulturalTargetType targetType,UUID targetId,
 /**
  * T2-C 2.4 : {@code OUTING} ou {@code EVENT} pour une reference {@code EVENT},
  * nul partout ailleurs. Une sortie et un evenement partagent le meme
  * {@code referenceType} ; c'est ce champ qui les distingue, pour que la carte du
  * fil porte « Acceder au groupe » plutot que « Voir l'evenement ».
  */
 String referenceSubtype){
 public PostCommand(String caption,PostVisibility visibility,UUID catalogAssetId,List<UUID>mediaIds,Set<String>hashtags){this(caption,visibility,catalogAssetId,mediaIds,hashtags,catalogAssetId==null?PostReferenceType.NONE:PostReferenceType.PLACE,catalogAssetId==null?null:catalogAssetId.toString(),null,null,null,null,null,null,null,null,null,null,null);}
 /** Forme sans le sous-type, pour les appelants qui n'en ont pas. */
 public PostCommand(String caption,PostVisibility visibility,UUID catalogAssetId,List<UUID> mediaIds,Set<String> hashtags,PostReferenceType referenceType,String referenceId,
  String countryCode,UUID adminLevel1Id,UUID adminLevel2Id,UUID cityId,UUID localityId,Double latitude,Double longitude,String languageCode,CulturalTargetType targetType,UUID targetId){
  this(caption,visibility,catalogAssetId,mediaIds,hashtags,referenceType,referenceId,countryCode,adminLevel1Id,adminLevel2Id,cityId,localityId,latitude,longitude,languageCode,targetType,targetId,null);
 }
}
