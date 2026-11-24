package com.yeyamo_mobile.api.notification_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;
public interface SpringDevicePushTokenRepository extends JpaRepository<DevicePushTokenEntity,UUID>{Optional<DevicePushTokenEntity>findByUserIdAndDeviceId(String userId,String deviceId);Optional<DevicePushTokenEntity>findByToken(String token);List<DevicePushTokenEntity>findByUserIdAndEnabledTrue(String userId);
 /**
  * Les jetons de notification poussee de cette personne.
  *
  * <p>Supprimes des la demande de suppression, et non a l'echeance : un
  * compte desactive ne doit plus faire sonner l'appareil. L'application
  * reenregistre son jeton a la prochaine connexion, ce qui couvre la
  * reactivation.</p>
  */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from DevicePushTokenEntity t where t.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);}
