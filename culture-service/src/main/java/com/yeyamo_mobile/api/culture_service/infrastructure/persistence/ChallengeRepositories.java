package com.yeyamo_mobile.api.culture_service.infrastructure.persistence;import com.yeyamo_mobile.api.culture_service.domain.*;import java.util.*;import org.springframework.data.domain.*;import org.springframework.data.jpa.repository.JpaRepository;public final class ChallengeRepositories{private ChallengeRepositories(){}public interface Challenges extends JpaRepository<CultureChallenge,UUID>{Page<CultureChallenge>findByStatus(CultureChallenge.Status status,Pageable p);}public interface Prompts extends JpaRepository<CultureChallengePrompt,UUID>{List<CultureChallengePrompt>findByChallengeIdOrderByDisplayOrder(UUID id);}public interface Participants extends JpaRepository<CultureChallengeParticipant,UUID>{Optional<CultureChallengeParticipant>findByChallengeIdAndUserId(UUID challenge,String user);List<CultureChallengeParticipant>findByUserIdOrderByJoinedAtDesc(String user);
 /** Les participations de cette personne, supprimees a l'effacement. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from CultureChallengeParticipant p where p.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);}public interface Submissions extends JpaRepository<CultureChallengeSubmission,UUID>{Optional<CultureChallengeSubmission>findByChallengeIdAndUserId(UUID challenge,String user);
 /**
  * Les soumissions d'un defi, sans celles d'un compte masque.
  *
  * <p>Cette lecture est publique : elle rend les contributions de tous les
  * participants. Le NOT EXISTS porte sur la <strong>personne</strong> et non
  * sur la soumission, donc une contribution deposee apres la desactivation, par
  * un jeton encore valide, disparait elle aussi.</p>
  */
 @org.springframework.data.jpa.repository.Query("""
         select s from CultureChallengeSubmission s
         where s.challengeId = :challengeId and s.status = :status
           and not exists (
             select 1 from CultureDeactivatedAuthor d
             where d.userId = s.userId and d.masked = true)
         """)
 Page<CultureChallengeSubmission>findByChallengeIdAndStatus(@org.springframework.data.repository.query.Param("challengeId")UUID challengeId,@org.springframework.data.repository.query.Param("status")CultureChallengeSubmission.Status status,Pageable p);
 /** Les soumissions de cette personne, pour les retirer a l'effacement. */
 List<CultureChallengeSubmission>findByUserId(String userId);}public interface Consents extends JpaRepository<CultureConsentDeclaration,UUID>{}
 /** La projection du cycle de vie des comptes (migration V7). */
 public interface DeactivatedAuthors extends JpaRepository<CultureDeactivatedAuthor,String>{}}
