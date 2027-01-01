package com.yeyamo_mobile.api.notification_service.infrastructure.channel;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.yeyamo_mobile.api.notification_service.application.DevicePushTokenService;
import com.yeyamo_mobile.api.notification_service.application.port.DevicePushTokenRepositoryPort;
import com.yeyamo_mobile.api.notification_service.application.port.ChannelSender;
import com.yeyamo_mobile.api.notification_service.domain.*;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.*;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * L'envoi d'une notification poussee vers Expo.
 *
 * <p>Un seul Jackson sur tout ce composant, et c'est Jackson 3
 * ({@code tools.jackson}) : c'est la version du convertisseur HTTP reel de
 * Spring Boot 4.1, donc celle que {@code retrieve().body(JsonNode.class)}
 * rend. Le mapper injecte est le bean {@code JsonMapper} de
 * {@code JacksonAutoConfiguration}, le meme que celui du convertisseur :
 * la reponse d'Expo et les donnees stockees de la notification sont lues
 * par la meme bibliotheque. Melanger les deux versions sur un meme flux ne
 * se voit pas a la lecture et casse la compilation ou, pire, l'execution.</p>
 */
@Component
public class PushChannelSender implements ChannelSender {
 private final RestClient client; private final JsonMapper mapper; private final String endpoint; private final String accessToken;
 private final SpringPushTicketRepository tickets; private final DevicePushTokenRepositoryPort devices; private final DevicePushTokenService deviceService;
 public PushChannelSender(RestClient.Builder builder,JsonMapper mapper,@Value("${notification.push.endpoint:https://exp.host/--/api/v2/push/send}")String endpoint,@Value("${notification.push.access-token:}")String token,SpringPushTicketRepository tickets,DevicePushTokenRepositoryPort devices,DevicePushTokenService deviceService){client=builder.build();this.mapper=mapper;this.endpoint=endpoint;accessToken=token;this.tickets=tickets;this.devices=devices;this.deviceService=deviceService;}
 public NotificationChannel channel(){return NotificationChannel.PUSH;}
 public void send(Delivery delivery,Notification notification){Map<String,Object>data=safeData(notification.dataJson());data.put("type",pushType(notification.eventType()));Map<String,Object>payload=new LinkedHashMap<>();payload.put("to",delivery.destination());var push = notification.deliveryText() == null ? null : notification.deliveryText().push();
  payload.put("title",push == null ? notification.title() : push.subject());/* CP 8.3. Le corps RENDU, et non un texte generique. Cette ligne ecrasait
     * le message des notifications de messagerie par « Vous avez recu un
     * nouveau message » -- c'est l'une des raisons pour lesquelles la poussee
     * ne nommait personne. La prudence qui l'avait motivee -- ne pas mettre le
     * contenu du message dans une notification -- est desormais portee par le
     * modele lui-meme, qui dit « X vous a envoye un message » sans apercu. */
  payload.put("body",push == null ? notification.body() : push.body());payload.put("sound","default");payload.put("channelId",channel(notification.eventType()));payload.put("data",data);RestClient.RequestBodySpec request=client.post().uri(endpoint).contentType(MediaType.APPLICATION_JSON);if(accessToken!=null&&!accessToken.isBlank())request.header("Authorization","Bearer "+accessToken);JsonNode response=request.body(payload).retrieve().body(JsonNode.class);JsonNode result=response==null?null:response.path("data");if(result!=null&&result.isArray())result=result.path(0);String status=text(result,"status"),ticketId=text(result,"id"),error=text(result==null?null:result.path("details"),"error"),message=text(result,"message");DevicePushToken device=devices.findByToken(delivery.destination()).orElseThrow(()->new IllegalStateException("Push device not found"));PushTicketEntity ticket=new PushTicketEntity();ticket.id=UUID.randomUUID();ticket.deliveryId=delivery.id();ticket.deviceTokenId=device.id();ticket.expoTicketId=ticketId;ticket.status="ok".equals(status)?"ACCEPTED":"ERROR";ticket.errorCode=error;ticket.errorMessage=message;ticket.createdAt=Instant.now();tickets.save(ticket);if("DeviceNotRegistered".equals(error))deviceService.invalidate(delivery.destination());if(!"ok".equals(status))throw new ExpoPushException(error==null?"EXPO_PUSH_ERROR":error,message);}
 private Map<String,Object>safeData(String json){try{JsonNode source=mapper.readTree(json);Map<String,Object>result=new LinkedHashMap<>();for(String key:List.of("conversationId","eventId","ticketId","bookingId","campaignId","profileId","targetId","postId","commentId","parentCommentId","shareId")){JsonNode value=source.get(key);if(value!=null&&value.isValueNode())result.put(key,value.asString());}return result;}catch(Exception e){return new LinkedHashMap<>();}}
 private String channel(String type){if(type.startsWith("messaging."))return"messages";if(type.startsWith("booking."))return"bookings";if(type.startsWith("ticket."))return"tickets";if(type.startsWith("event."))return"events";if(type.startsWith("campaign."))return"promotions";if(type.startsWith("user.password"))return"security";if(type.startsWith("user.")||type.startsWith("social.")||type.startsWith("interaction."))return"social";return"default";}
 private String pushType(String type){return switch(type){// CP 8.3. Le message de groupe garde le MEME type de poussee : le mobile
  // s'en sert pour ouvrir la conversation, et un type inconnu la casserait.
  case"messaging.message.sent","messaging.group.message.sent"->"MESSAGE_RECEIVED";case"interaction.like.added"->"POST_LIKED";case"interaction.comment.created"->"COMMENT_REPLIED";case"interaction.post.shared"->"POST_REPOSTED";case"booking.confirmed"->"BOOKING_CONFIRMED";case"booking.cancelled"->"BOOKING_CANCELLED";case"ticket.purchased"->"TICKET_PURCHASED";case"ticket.issued"->"TICKET_CONFIRMED";case"campaign.approved"->"CAMPAIGN_APPROVED";case"campaign.rejected"->"CAMPAIGN_REJECTED";default->type.toUpperCase(Locale.ROOT).replace('.','_');};}
 private String text(JsonNode n,String field){JsonNode value=n==null?null:n.get(field);return value==null||value.isNull()?null:value.asString();}
 public static class ExpoPushException extends RuntimeException{private final String code;public ExpoPushException(String code,String message){super(message==null?code:message);this.code=code;}public String code(){return code;}}
}
