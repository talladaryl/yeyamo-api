package com.yeyamo_mobile.api.notification_service.domain;
import java.time.Instant;
/**
 * Les preferences de notification d'un compte.
 *
 * <p>{@code weeklyDigestEnabled} (AP 3.2) est l'interrupteur du resume
 * hebdomadaire, separe de {@code emailEnabled} a dessein : sans lui, refuser le
 * resume obligeait a couper TOUS les courriels, donc aussi la confirmation d'une
 * reservation et l'alerte de securite. La colonne vaut VRAI par defaut, ce qui
 * est sans effet tant que {@code emailEnabled} est faux -- et il l'est pour qui
 * n'a pas d'adresse.</p>
 */
public record NotificationPreference(String userId,boolean inAppEnabled,boolean emailEnabled,boolean pushEnabled,String emailAddress,String pushToken,String locale,boolean weeklyDigestEnabled,Instant updatedAt){
 public NotificationPreference{if(userId==null||userId.isBlank())throw new IllegalArgumentException("userId is required");locale=locale==null||locale.isBlank()?"fr":locale.toLowerCase();if(emailEnabled&&(emailAddress==null||emailAddress.isBlank()))throw new IllegalArgumentException("emailAddress is required when email is enabled");if(pushEnabled&&(pushToken==null||pushToken.isBlank()))throw new IllegalArgumentException("pushToken is required when push is enabled");}
 public static NotificationPreference defaults(String userId,String email){return new NotificationPreference(userId,true,email!=null&&!email.isBlank(),false,email,null,"fr",true,Instant.now());}
 public boolean enabled(NotificationChannel c){return switch(c){case IN_APP->inAppEnabled;case EMAIL->emailEnabled;case PUSH->pushEnabled;};}
 public String destination(NotificationChannel c){return switch(c){case IN_APP->userId;case EMAIL->emailAddress;case PUSH->pushToken;};}
}
