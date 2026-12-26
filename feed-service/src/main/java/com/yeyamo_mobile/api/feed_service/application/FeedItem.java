package com.yeyamo_mobile.api.feed_service.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/**
 * Feed item - can be organic content or sponsored placement
 */
public record FeedItem(
    // Common fields
    String itemType,  // "ORGANIC" or "SPONSORED"
    
    // Organic content fields (present when itemType=ORGANIC)
    UUID postId,
    String authorId,
    String caption,
    UUID catalogAssetId,
    String cardType,
    String referenceType,
    String referenceId,
    List<UUID> mediaIds,
    List<String> hashtags,
    Instant publishedAt,
    long likes,
    long comments,
    long shares,
    double rankingScore,
    
    // Sponsored content fields (present when itemType=SPONSORED)
    String deliveryId,
    String campaignId,
    String sponsorId,
    String promotedEntityType,
    String promotedEntityId,
    Map<String, Object> creative,
    BigDecimal bidAmount,
    String trackingToken,
    String impressionTrackingToken,
    String clickTrackingToken
    ,FeedLinkedContent linkedContent
    /** Non nul quand la legende a ete corrigee : le mobile affiche « Modifie ». */
    ,Instant editedAt
    /**
     * Le titre de l'element associe, ou null (C6 0.3).
     *
     * <p>Ajout de champ, jamais obligatoire : une carte qui le recoit nul
     * affiche le libelle du type seul, comme avant.</p>
     */
    ,String referenceTitle
    /**
     * T2-D 5.2 : l'etat de l'element associe, {@code ACTIVE} ou {@code CANCELLED}.
     *
     * <p>Ajout de champ, jamais obligatoire : nul se lit comme actif. Quand il
     * vaut {@code CANCELLED}, la carte dit « Evenement annule » et desactive ses
     * actions -- la publication, elle, reste visible.</p>
     */
    ,String referenceState
    /**
     * H2 2.3 : {@code OUTING} ou {@code EVENT}, pour une reference {@code EVENT}.
     *
     * <p>Ce champ MANQUAIT. Une sortie et un evenement partagent le meme
     * {@code referenceType}, et c'est lui qui les distingue : sans lui, le fil
     * portait « Acceder au groupe » sur TOUTE publication d'activite, evenements
     * compris -- alors qu'un evenement n'a pas de groupe en V1 (decision T2-C).
     * content-service le posait pourtant depuis T2-C 2.4, mais ne l'emettait pas.
     * Le detail d'une publication, qui lit content-service directement, appliquait
     * donc la regle ; le fil, non.</p>
     *
     * <p>Ajout de champ, jamais obligatoire : nul garde le libelle d'avant.</p>
     */
    ,String referenceSubtype
) {
    public record FeedLinkedContent(String type, UUID id, String title) { }
    
    /**
     * Create organic feed item (backward compatible)
     */
    public static FeedItem organic(
            UUID postId,
            String authorId,
            String caption,
            UUID catalogAssetId,
            List<UUID> mediaIds,
            List<String> hashtags,
            Instant publishedAt,
            long likes,
            long comments,
            long shares,
            double rankingScore) {
        return organic(postId,authorId,caption,catalogAssetId,catalogAssetId==null?"SOCIAL":"PLACE",catalogAssetId==null?"NONE":"PLACE",catalogAssetId==null?null:catalogAssetId.toString(),mediaIds,hashtags,publishedAt,likes,comments,shares,rankingScore);
    }

    public static FeedItem organic(UUID postId,String authorId,String caption,UUID catalogAssetId,String cardType,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,Instant publishedAt,long likes,long comments,long shares,double rankingScore) {
        return organic(postId,authorId,caption,catalogAssetId,cardType,referenceType,referenceId,mediaIds,hashtags,publishedAt,likes,comments,shares,rankingScore,null);
    }

    public static FeedItem organic(UUID postId,String authorId,String caption,UUID catalogAssetId,String cardType,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,Instant publishedAt,long likes,long comments,long shares,double rankingScore,Instant editedAt) {
        return organic(postId,authorId,caption,catalogAssetId,cardType,referenceType,referenceId,mediaIds,hashtags,publishedAt,likes,comments,shares,rankingScore,editedAt,null);
    }

    /** Meme element, avec le titre de l'association (C6 0.3), sans son etat. */
    public static FeedItem organic(UUID postId,String authorId,String caption,UUID catalogAssetId,String cardType,String referenceType,String referenceId,List<UUID>mediaIds,List<String>hashtags,Instant publishedAt,long likes,long comments,long shares,double rankingScore,Instant editedAt,String referenceTitle) {
        return new FeedItem(
            "ORGANIC",
            postId, authorId, caption, catalogAssetId, cardType, referenceType, referenceId, mediaIds, hashtags,
            publishedAt, likes, comments, shares, rankingScore,
            null, null, null, null, null, null, null, null, null, null, null, editedAt, referenceTitle, null,
            null
        );
    }

    /** Meme element, avec l'etat de l'association (T2-D 5.2). */
    public static FeedItem organic(UUID postId,String authorId,String caption,UUID catalogAssetId,String cardType,String referenceType,String referenceId,List<UUID> mediaIds,List<String> hashtags,Instant publishedAt,long likes,long comments,long shares,double rankingScore,Instant editedAt,String referenceTitle,String referenceState){
        return new FeedItem(
            "ORGANIC",
            postId, authorId, caption, catalogAssetId, cardType, referenceType, referenceId, mediaIds, hashtags,
            publishedAt, likes, comments, shares, rankingScore,
            null, null, null, null, null, null, null, null, null, null, null, editedAt, referenceTitle, referenceState,
            null
        );
    }

    /** Meme element, avec le sous-type de l'association (H2 2.3). */
    public static FeedItem organic(UUID postId,String authorId,String caption,UUID catalogAssetId,String cardType,String referenceType,String referenceId,List<UUID> mediaIds,List<String> hashtags,Instant publishedAt,long likes,long comments,long shares,double rankingScore,Instant editedAt,String referenceTitle,String referenceState,String referenceSubtype){
        return new FeedItem(
            "ORGANIC",
            postId, authorId, caption, catalogAssetId, cardType, referenceType, referenceId, mediaIds, hashtags,
            publishedAt, likes, comments, shares, rankingScore,
            null, null, null, null, null, null, null, null, null, null, null, editedAt, referenceTitle, referenceState,
            referenceSubtype
        );
    }
    
    /**
     * Create sponsored feed item
     */
    public static FeedItem sponsored(
            String deliveryId,
            String campaignId,
            String promotedEntityType,
            String promotedEntityId,
            Map<String, Object> creative,
            BigDecimal bidAmount,
            String trackingToken) {
        return sponsored(deliveryId, campaignId, null, promotedEntityType, promotedEntityId,
                creative, bidAmount, trackingToken, trackingToken, trackingToken);
    }

    public static FeedItem sponsored(
            String deliveryId,
            String campaignId,
            String promotedEntityType,
            String promotedEntityId,
            Map<String, Object> creative,
            BigDecimal bidAmount,
            String trackingToken,
            String impressionTrackingToken,
            String clickTrackingToken) {
        return sponsored(deliveryId, campaignId, null, promotedEntityType, promotedEntityId,
                creative, bidAmount, trackingToken, impressionTrackingToken, clickTrackingToken);
    }

    public static FeedItem sponsored(
            String deliveryId,
            String campaignId,
            String sponsorId,
            String promotedEntityType,
            String promotedEntityId,
            Map<String, Object> creative,
            BigDecimal bidAmount,
            String trackingToken,
            String impressionTrackingToken,
            String clickTrackingToken) {
        return new FeedItem(
            "SPONSORED",
            null, null, null, null, null, null, null, null, null, null, 0, 0, 0, 0,
            deliveryId, campaignId, sponsorId, promotedEntityType, promotedEntityId,
            creative, bidAmount, trackingToken, impressionTrackingToken, clickTrackingToken, null, null, null, null,
            // H2 2.3 : un encart sponsorise n'a pas de sous-type d'association.
            null
        );
    }

    public FeedItem withLinkedContent(FeedLinkedContent content) {
        return new FeedItem(itemType, postId, authorId, caption, catalogAssetId, cardType, referenceType, referenceId,
            mediaIds, hashtags, publishedAt, likes, comments, shares, rankingScore, deliveryId, campaignId, sponsorId,
            promotedEntityType, promotedEntityId, creative, bidAmount, trackingToken,
            impressionTrackingToken, clickTrackingToken, content, editedAt, referenceTitle, referenceState,
            referenceSubtype);
    }
    
    public boolean isSponsored() {
        return "SPONSORED".equals(itemType);
    }
    
    public boolean isOrganic() {
        return "ORGANIC".equals(itemType);
    }
}
