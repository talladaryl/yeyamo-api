package com.yeyamo_mobile.api.event_service.service;
import java.time.Instant;import java.util.UUID;import org.springframework.data.domain.*;import org.springframework.data.jpa.domain.Specification;import org.springframework.http.HttpStatus;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import com.yeyamo_mobile.api.event_service.dto.*;import com.yeyamo_mobile.api.event_service.enums.EventStatus;import com.yeyamo_mobile.api.event_service.enums.SocialDistributionStatus;import com.yeyamo_mobile.api.event_service.event.EventPublisher;import com.yeyamo_mobile.api.event_service.exception.ApiException;import com.yeyamo_mobile.api.event_service.models.Event;import com.yeyamo_mobile.api.event_service.repository.EventRepository;
@Service public class AdminEventService{
 private final EventRepository repository;private final EventPublisher publisher;public AdminEventService(EventRepository repository,EventPublisher publisher){this.repository=repository;this.publisher=publisher;}
 @Transactional(readOnly=true)public Page<AdminEventResponse>search(String search,EventStatus status,Long regionId,Long cityId,UUID organizerId,UUID partnerId,UUID placeId,Long categoryId,Instant startFrom,Instant startTo,Pageable pageable){Specification<Event>s=(r,q,c)->c.conjunction();if(search!=null&&!search.isBlank())s=s.and((r,q,c)->c.like(c.lower(r.get("title")),"%"+search.trim().toLowerCase()+"%"));if(status!=null)s=s.and((r,q,c)->c.equal(r.get("status"),status));if(regionId!=null)s=s.and((r,q,c)->c.equal(r.get("regionId"),regionId));if(cityId!=null)s=s.and((r,q,c)->c.equal(r.get("cityId"),cityId));if(organizerId!=null)s=s.and((r,q,c)->c.equal(r.get("organizerId"),organizerId));if(partnerId!=null)s=s.and((r,q,c)->c.equal(r.get("partnerId"),partnerId));if(placeId!=null)s=s.and((r,q,c)->c.equal(r.get("placeId"),placeId));if(categoryId!=null)s=s.and((r,q,c)->c.equal(r.get("categoryId"),categoryId));if(startFrom!=null)s=s.and((r,q,c)->c.greaterThanOrEqualTo(r.get("startAt"),startFrom));if(startTo!=null)s=s.and((r,q,c)->c.lessThanOrEqualTo(r.get("startAt"),startTo));return repository.findAll(s,pageable).map(AdminEventResponse::from);}
 @Transactional(readOnly=true)public AdminEventResponse get(UUID id){return AdminEventResponse.from(required(id));}
 @Transactional public AdminEventResponse create(AdminEventRequest request,String correlation,String actor){validate(request);Event e=new Event();apply(e,request);e.setRegisteredCount(0);if(e.getStatus()==null)e.setStatus(EventStatus.DRAFT);Event saved=repository.save(e);publisher.publishCreated(saved,correlation,actor);return AdminEventResponse.from(saved);}
 @Transactional public AdminEventResponse update(UUID id,AdminEventRequest request,String correlation,String actor){Event e=required(id);if(java.util.Set.of(EventStatus.ARCHIVED,EventStatus.CANCELLED,EventStatus.COMPLETED).contains(e.getStatus()))throw conflict("EVENT_NOT_MODIFIABLE");validate(request);apply(e,request);Event saved=repository.save(e);publisher.publishUpdated(saved,correlation,actor);return AdminEventResponse.from(saved);}
 /**
  * Le changement de statut demande par un administrateur.
  *
  * <p>T2-C 1.3 : la cible passe par {@link EventStatus#canonical()}, pour qu'une
  * demande portant l'alias {@code PENDING} -- un ancien client, un ancien script
  * d'administration -- ecrive bien {@code PENDING_REVIEW} et non l'alias.</p>
  */
 @Transactional public AdminEventResponse transition(UUID id,EventStatus requested,String reason,String correlation,String actor){EventStatus target=requested.canonical();Event e=required(id);if(!allowed(e.getStatus(),target))throw conflict("INVALID_STATUS_TRANSITION");if(target==EventStatus.PUBLISHED)requestSocialDistributionOnce(e);e.setStatus(target);Event saved=repository.save(e);if(target==EventStatus.PUBLISHED)publisher.publishPublished(saved,correlation,actor);else if(target==EventStatus.CANCELLED)publisher.publishCancelled(saved,correlation,actor);else if(target==EventStatus.COMPLETED)publisher.publishCompleted(saved,correlation,actor);else publisher.publishUpdated(saved,correlation,actor);return AdminEventResponse.from(saved);}
 private boolean allowed(EventStatus current,EventStatus target){return switch(current){case DRAFT->target==EventStatus.PENDING_REVIEW||target==EventStatus.ARCHIVED;case PENDING,PENDING_REVIEW->java.util.Set.of(EventStatus.PUBLISHED,EventStatus.REJECTED,EventStatus.ARCHIVED).contains(target);case PUBLISHED->java.util.Set.of(EventStatus.SUSPENDED,EventStatus.CANCELLED,EventStatus.COMPLETED,EventStatus.ARCHIVED).contains(target);case SUSPENDED->java.util.Set.of(EventStatus.PUBLISHED,EventStatus.REJECTED,EventStatus.ARCHIVED).contains(target);case REJECTED->java.util.Set.of(EventStatus.DRAFT,EventStatus.ARCHIVED).contains(target);case ARCHIVED,CANCELLED,COMPLETED->false;};}
 private void validate(AdminEventRequest r){if(!r.endAt().isAfter(r.startAt()))throw new ApiException("INVALID_DATES","La date de fin doit etre posterieure au debut",HttpStatus.BAD_REQUEST);}
 private void apply(Event e,AdminEventRequest r){e.setPlaceId(r.placeId());e.setOrganizerId(r.organizerId());e.setPartnerId(r.partnerId());e.setRegionId(r.regionId());e.setCityId(r.cityId());e.setCategoryId(r.categoryId());e.setTitle(r.title());e.setDescription(r.description());e.setStartAt(r.startAt());e.setEndAt(r.endAt());e.setCapacity(r.capacity());if(r.status()!=null)e.setStatus(r.status());}
 /**
  * Toute publication cree une publication, une seule fois (T2-C 7.1).
  *
  * <p>La MEME regle que {@code EventService.requestSocialDistributionOnce} : la
  * demande n'est posee que si rien n'a encore ete demande ET qu'aucune
  * publication n'existe. Une transition d'administrateur vers PUBLISHED passait
  * ici sans jamais rien demander, exactement comme la route du partenaire.</p>
  */
 private void requestSocialDistributionOnce(Event e){
  boolean alreadyPublished=e.getFeedPostId()!=null||e.getStoryId()!=null;
  boolean alreadyRequested=e.getFeedDistributionStatus()!=SocialDistributionStatus.NOT_REQUESTED
   ||e.getStoryDistributionStatus()!=SocialDistributionStatus.NOT_REQUESTED;
  if(alreadyPublished||alreadyRequested){markSocialDistributionProcessing(e);return;}
  e.setPublishToFeed(true);
  e.setFeedDistributionStatus(SocialDistributionStatus.PENDING_MODERATION);
  markSocialDistributionProcessing(e);
 }

 private void markSocialDistributionProcessing(Event e){if(e.isPublishToFeed()&&e.getFeedDistributionStatus()==SocialDistributionStatus.PENDING_MODERATION)e.setFeedDistributionStatus(SocialDistributionStatus.PROCESSING);if(e.isPublishToStory()&&e.getStoryDistributionStatus()==SocialDistributionStatus.PENDING_MODERATION)e.setStoryDistributionStatus(SocialDistributionStatus.PROCESSING);}
 private Event required(UUID id){return repository.findById(id).orElseThrow(()->new ApiException("EVENT_NOT_FOUND","Evenement introuvable",HttpStatus.NOT_FOUND));}private ApiException conflict(String code){return new ApiException(code,"Transition evenement non autorisee",HttpStatus.CONFLICT);}
}
