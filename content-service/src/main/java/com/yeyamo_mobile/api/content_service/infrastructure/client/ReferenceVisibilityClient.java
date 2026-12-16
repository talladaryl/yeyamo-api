package com.yeyamo_mobile.api.content_service.infrastructure.client;
import com.yeyamo_mobile.api.content_service.application.ContentException;import com.yeyamo_mobile.api.content_service.application.port.ReferenceVisibilityPort;import com.yeyamo_mobile.api.content_service.domain.model.CulturalTargetType;import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;import java.util.Map;import java.util.UUID;import org.springframework.beans.factory.annotation.Value;import org.springframework.stereotype.Component;import org.springframework.web.client.*;
@Component public class ReferenceVisibilityClient implements ReferenceVisibilityPort{private final RestClient rest;private final String catalog;private final String culture;private final String place;private final String event;private final String partner;public ReferenceVisibilityClient(RestClient.Builder b,@Value("${yeyamo.services.catalog:http://catalog-service:8088}")String c,@Value("${yeyamo.services.culture:http://culture-service:8115}")String u,@Value("${yeyamo.services.place:http://place-service:8084}")String p,@Value("${yeyamo.services.event:http://event-service:8085}")String e,@Value("${yeyamo.services.partner:http://partner-service:8087}")String a){rest=b.build();catalog=c;culture=u;place=p;event=e;partner=a;}
 public void requirePublic(PostReferenceType type,String id){resolveTitle(type,id);}

 /**
  * Verifie la reference ET en rend le titre, en UN SEUL appel (C6c L2).
  *
  * <p>La verification lisait deja la ressource puis jetait son corps
  * ({@code toBodilessEntity}). Le corps est desormais conserve, et le titre en
  * est extrait : aucune requete de plus qu'avant.</p>
  *
  * <p>Le champ du titre differe d'un service a l'autre, et ce n'est pas une
  * negligence : {@code PlaceResponse} porte {@code name}, {@code EventResponse}
  * et {@code ChallengeResponse} portent {@code title}, {@code LessonDetail}
  * imbrique le sien sous {@code lesson.title}, et {@code ContentResponse} -- les
  * proverbes et les recettes -- n'expose PAS de titre : son seul libelle stable
  * est {@code slug}, les titres humains vivant dans ses traductions. Le mobile
  * retombe donc sur le libelle du type quand rien n'est lisible.</p>
  *
  * @return le titre, ou {@code null} si la reponse n'en porte aucun
  */
 @Override public String resolveTitle(PostReferenceType type,String id){
  if(type==null||type==PostReferenceType.NONE)return null;
  String url=switch(type){case PLACE->place+"/api/v1/places/"+id;case EVENT->event+"/api/v1/events/"+id;case ARTWORK->catalog+"/api/v1/artworks/"+id;case CULTURE_CONTENT->culture+"/api/v1/culture/contents/"+id;case LANGUAGE_LESSON->culture+"/api/v1/culture/language-lessons/"+id;case CULTURE_CHALLENGE->culture+"/api/v1/culture/challenges/"+id;case ARTISAN->partner+"/api/v1/artisans/"+id;case NONE->null;};
  Map<String,Object> body;
  try{@SuppressWarnings("unchecked") Map<String,Object> read=rest.get().uri(url).retrieve().body(Map.class);body=read;}
  catch(RestClientResponseException ex){throw new ContentException("REFERENCE_NOT_PUBLIC","Referenced resource does not exist or is not public");}
  catch(ResourceAccessException ex){throw new ContentException("REFERENCE_UNAVAILABLE","Referenced resource validation is temporarily unavailable");}
  return titleOf(type,body);}

 /** Le champ qui porte le titre, type par type. Aucune invention : null si absent. */
 static String titleOf(PostReferenceType type,Map<String,Object> body){
  if(body==null)return null;
  Object value=switch(type){
   case PLACE,ARTISAN->first(body,"name","displayName","tradeName");
   case EVENT,ARTWORK,CULTURE_CHALLENGE->first(body,"title","name");
   // LessonDetail : { lesson: { title }, items, exercises }.
   case LANGUAGE_LESSON->body.get("lesson") instanceof Map<?,?> lesson?first(castMap(lesson),"title","name"):first(body,"title","name");
   // ContentResponse n'a ni title ni name : `slug` est son seul libelle stable.
   case CULTURE_CONTENT->first(body,"title","slug");
   case NONE->null;};
  if(!(value instanceof String text))return null;
  String trimmed=text.trim();
  return trimmed.isEmpty()?null:trimmed;}

 private static Object first(Map<String,Object> body,String... keys){for(String key:keys){Object value=body.get(key);if(value instanceof String text&&!text.isBlank())return text;}return null;}

 @SuppressWarnings("unchecked") private static Map<String,Object> castMap(Map<?,?> value){return (Map<String,Object>)value;}
 public void requireCultureTarget(CulturalTargetType type,UUID id){resolveCultureTargetTitle(type,id);}

 /**
  * Verifie la cible culturelle ET en rend le titre (C6c L2).
  *
  * <p>Le corps etait deja lu pour comparer {@code type} : il sert maintenant
  * aussi a lire le libelle. Toujours une seule requete.</p>
  */
 @Override public String resolveCultureTargetTitle(CulturalTargetType type,UUID id){try{@SuppressWarnings("unchecked") Map<String,Object> body=rest.get().uri(culture+"/api/v1/culture/contents/"+id).retrieve().body(Map.class);if(body==null||!type.name().equals(body.get("type")))throw new ContentException("CULTURE_TARGET_INVALID","The cultural target does not match targetType");return titleOf(PostReferenceType.CULTURE_CONTENT,body);}catch(ContentException ex){throw ex;}catch(RestClientResponseException ex){throw new ContentException("CULTURE_TARGET_INVALID","The cultural target is not public or no longer exists");}catch(ResourceAccessException ex){throw new ContentException("REFERENCE_UNAVAILABLE","Referenced resource validation is temporarily unavailable");}}
}
