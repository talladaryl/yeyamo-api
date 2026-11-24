package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.time.*;import jakarta.persistence.*;
@Entity@Table(name="gamification_profiles")public class ProfileEntity{@Id@Column(name="user_id",length=120)String userId;@Column(name="total_xp",nullable=false)long totalXp;@Column(nullable=false)int level;@Column(name="current_streak",nullable=false)int currentStreak;@Column(name="longest_streak",nullable=false)int longestStreak;@Column(name="last_activity_date")LocalDate lastActivityDate;@Column(name="updated_at",nullable=false)Instant updatedAt;
 /** Vrai quand le compte est en attente de suppression (migration V4). */
 @Column(nullable=false)boolean deactivated;
 /** Date du dernier evenement de cycle applique (migration V4). */
 @Column(name="lifecycle_event_at")Instant lifecycleEventAt;
 @Version long version;
 public String getUserId(){return userId;}
 public boolean isDeactivated(){return deactivated;}
 public void setDeactivated(boolean value){deactivated=value;}
 public Instant getLifecycleEventAt(){return lifecycleEventAt;}
 public void setLifecycleEventAt(Instant value){lifecycleEventAt=value;}
}
