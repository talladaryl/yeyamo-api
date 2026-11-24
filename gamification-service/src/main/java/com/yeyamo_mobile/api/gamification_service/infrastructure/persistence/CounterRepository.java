package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;public interface CounterRepository extends JpaRepository<CounterEntity,CounterId>{List<CounterEntity>findByIdUserId(String userId);
 /**
  * Les compteurs de cette personne.
  *
  * <p>{@code e.id.userId} et non {@code e.userId} : CounterEntity porte un
  * {@code @EmbeddedId CounterId}, qui regroupe le porteur et le type.</p>
  */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from CounterEntity e where e.id.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
