package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SpringDataStoryViewRepository extends JpaRepository<StoryViewEntity, StoryViewEntity.StoryViewId> {
    
    // Compter les vues d'une story
    long countByStoryId(UUID storyId);
    
    // Récupérer les viewers d'une story
    List<StoryViewEntity> findByStoryIdOrderByViewedAtDesc(UUID storyId);
    
    // Vérifier si un utilisateur a déjà vu une story
    boolean existsByStoryIdAndViewerId(UUID storyId, String viewerId);
    
    // Récupérer les IDs des stories vues par un utilisateur
    @Query("SELECT sv.storyId FROM StoryViewEntity sv WHERE sv.viewerId = :viewerId")
    List<UUID> findStoryIdsByViewer(String viewerId);

    // ─── C5 K4 : la liste des vues, pour l'auteur de la story ────────────────
    //
    // Pagination par curseur sur (viewedAt DESC, viewerId ASC). Un simple
    // décalage de page se décalerait à chaque vue nouvelle : la liste bouge
    // pendant qu'on la lit. Le tri porte un second critère parce que deux vues
    // peuvent tomber sur le même instant.
    //
    // `excluded` ne doit jamais être vide : une clause `NOT IN ()` est invalide.
    // L'appelant passe donc au minimum l'identifiant de l'auteur, qui est de
    // toute façon exclu de sa propre liste.

    @Query("SELECT v FROM StoryViewEntity v WHERE v.storyId = :storyId AND v.viewerId NOT IN :excluded"
            + " ORDER BY v.viewedAt DESC, v.viewerId ASC")
    List<StoryViewEntity> findViewers(UUID storyId, Collection<String> excluded, Pageable pageable);

    @Query("SELECT v FROM StoryViewEntity v WHERE v.storyId = :storyId AND v.viewerId NOT IN :excluded"
            + " AND (v.viewedAt < :beforeAt OR (v.viewedAt = :beforeAt AND v.viewerId > :beforeViewerId))"
            + " ORDER BY v.viewedAt DESC, v.viewerId ASC")
    List<StoryViewEntity> findViewersAfterCursor(UUID storyId, Collection<String> excluded, Instant beforeAt,
            String beforeViewerId, Pageable pageable);

    @Query("SELECT COUNT(v) FROM StoryViewEntity v WHERE v.storyId = :storyId AND v.viewerId NOT IN :excluded")
    long countViewers(UUID storyId, Collection<String> excluded);
}
