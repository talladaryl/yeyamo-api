package com.yeyamo_mobile.api.event_service.models;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.enums.EventVisibility;
import com.yeyamo_mobile.api.event_service.enums.SocialDistributionStatus;
import com.yeyamo_mobile.shared.geography.GeographicFields;

import jakarta.persistence.Column;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "events")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "place_id")
    private UUID placeId;
    @Column(name = "owner_user_id", length = 120) private String ownerUserId;
    @Column(name="organizer_id") private UUID organizerId;
    @Column(name="partner_id") private UUID partnerId;
    @Column(name="region_id") private Long regionId;
    @Column(name="city_id") private Long cityId;
    @Column(name="category_id") private Long categoryId;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "location_name", length = 255) private String locationName;
    @Column(name = "location_address", length = 500) private String locationAddress;
    @Column(name = "location_latitude") private Double locationLatitude;
    @Column(name = "location_longitude") private Double locationLongitude;
    /** Reference du lieu choisi dans la recherche d'adresse. Facultative, jamais affichee. */
    @Column(name = "location_place_id", length = 512) private String locationPlaceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EventVisibility visibility = EventVisibility.PUBLIC;

    @Column(name = "allow_uninvited_participants", nullable = false) private boolean allowUninvitedParticipants = true;
    @Column(name = "comments_participants_only", nullable = false) private boolean commentsParticipantsOnly;
    @Column(name = "show_participants", nullable = false) private boolean showParticipants = true;
    @Column(name = "sharing_enabled", nullable = false) private boolean sharingEnabled = true;

    @Column(name = "cover_media_id")
    private UUID coverMediaId;

    /**
     * La NATURE de la couverture : {@code IMAGE}, {@code VIDEO}, ou nul (F2.2).
     *
     * <p><strong>Pourquoi elle est stockee.</strong> {@code coverMediaId} dit quel
     * media est la couverture, jamais de quelle nature il est. Sans ce champ, une
     * carte d'Explorer ne peut pas savoir s'il faut y poser le badge de lecture --
     * et le decouvrir demanderait une requete a media-service PAR CARTE affichee.
     * Le type est pose a l'ecriture, par la verification de propriete qui le
     * connait deja ({@code MediaOwnershipClient.requireOwnedMediaTypes}).</p>
     *
     * <p><strong>Nul veut dire « on ne sait pas encore ».</strong> C'est l'etat des
     * evenements crees avant F2.2, et le rattrapage le resout en demandant a
     * media-service. Une carte sans type se comporte exactement comme avant :
     * aucun badge, ce qui est le bon defaut -- un badge pose a tort sur une photo
     * serait pire qu'un badge absent sur une video.</p>
     */
    @Column(name = "cover_media_type", length = 16)
    private String coverMediaType;

    @Column(name = "publish_to_feed", nullable = false)
    private boolean publishToFeed;

    @Column(name = "publish_to_story", nullable = false)
    private boolean publishToStory;

    @Enumerated(EnumType.STRING)
    @Column(name = "feed_distribution_status", nullable = false, length = 40)
    private SocialDistributionStatus feedDistributionStatus = SocialDistributionStatus.NOT_REQUESTED;

    @Enumerated(EnumType.STRING)
    @Column(name = "story_distribution_status", nullable = false, length = 40)
    private SocialDistributionStatus storyDistributionStatus = SocialDistributionStatus.NOT_REQUESTED;

    @Column(name = "feed_post_id")
    private UUID feedPostId;

    @Column(name = "story_id")
    private UUID storyId;

    @Column(name = "feed_distribution_reason", length = 1000)
    private String feedDistributionReason;

    @Column(name = "story_distribution_reason", length = 1000)
    private String storyDistributionReason;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    // T2-C 1.3 : statut canonique d'attente de moderation. `PENDING` n'est plus ecrit.
    private EventStatus status = EventStatus.PENDING_REVIEW;

    /**
     * Facultative pour un evenement de partenaire : les quantites des types de
     * billets suffisent. Obligatoire pour une sortie d'explorateur.
     */
    @Column
    private Integer capacity;

    @Enumerated(EnumType.STRING)
    @Column(name = "organizer_type", nullable = false, length = 20)
    private OrganizerType organizerType = OrganizerType.EXPLORER;

    /**
     * Sortie ou evenement (T2-C 2.3).
     *
     * <p>La frontiere entre les deux modeles, persistee. Nullable en base pour
     * que la migration {@code V17} puisse remplir les lignes existantes sans
     * verrou ni valeur par defaut imposee ; toute activite creee depuis T2-C la
     * porte. Une lecture ne doit jamais s'appuyer sur {@code null} : utiliser
     * {@link #activityKind()}, qui retombe sur la regle de classement.</p>
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "activity_kind", length = 20)
    private com.yeyamo_mobile.api.event_service.enums.ActivityKind activityKind;

    /**
     * Le type de l'activite, jamais nul.
     *
     * <p>Rend la valeur persistee si elle existe, sinon la deduit de
     * {@code organizerType} par la MEME regle que la migration. Une activite
     * d'avant T2-C, ou une activite qu'un test construit sans passer par la
     * creation, est donc classee de facon identique.</p>
     */
    public com.yeyamo_mobile.api.event_service.enums.ActivityKind activityKind() {
        return activityKind != null ? activityKind
                : com.yeyamo_mobile.api.event_service.enums.ActivityKind.of(organizerType);
    }

    /**
     * L'activite est-elle TERMINEE ? La regle, ecrite une seule fois (T2-C 5.1).
     *
     * <p><strong>Le defaut corrige.</strong> {@code finished = endAt.isBefore(now)}
     * n'existait que dans {@code matchesScope} et {@code summarize}, c'est-a-dire
     * UNIQUEMENT dans la liste « Mes evenements » du partenaire. Le detail public
     * et la garde d'inscription lisaient {@code status}, qui reste
     * {@code PUBLISHED} apres la date de fin -- {@code COMPLETED} n'etant jamais
     * pose automatiquement. L'activite du 10 decembre acceptait donc toujours une
     * participation : c'est C1.</p>
     *
     * <p><strong>Pourquoi la comparaison ne depend d'aucun fuseau.</strong>
     * {@code endAt} est un {@link Instant}, donc un point du temps absolu :
     * « est-il passe ? » se tranche sans fuseau. Africa/Douala n'intervient que
     * pour ECRIRE la date -- « termine depuis le 11 decembre » -- et cet
     * affichage appartient a l'application, qui connait deja ce fuseau.</p>
     *
     * <p>Une activite sans date de fin n'est jamais terminee : la colonne
     * {@code end_at} est {@code NOT NULL} depuis {@code V1}, donc ce cas
     * n'existe pas en base ; le filet est la pour une entite construite en
     * memoire.</p>
     */
    public boolean isClosed() {
        return isClosedAt(Instant.now());
    }

    /** La meme regle, a un instant donne : c'est ce que les tests appellent. */
    public boolean isClosedAt(Instant now) {
        return endAt != null && endAt.isBefore(now);
    }

    /**
     * L'instant ou l'activite s'est terminee, ou {@code null} si elle ne l'est pas.
     *
     * <p>Rendu tel quel aux clients : c'est la date de fin, pas celle ou le
     * serveur l'a constate -- il ne le constate jamais, il le calcule.</p>
     */
    public Instant closedAt() {
        return closedAt(Instant.now());
    }

    /**
     * La meme regle, a un instant donne (F0.1).
     *
     * <p><strong>Pourquoi cette surcharge existe.</strong>
     * {@code AFinishedActivityRefusesEveryoneTest} figeait un instant
     * ({@code NOW = 2026-12-24T12:00:00Z}) et construisait des activites
     * relativement a lui, mais appelait {@code closedAt()} -- qui lisait
     * {@code Instant.now()}. Tant que la date figee etait dans le futur, le test
     * passait ; le 28 decembre, l'activite « a venir » du test etait devenue
     * passee, et le test echouait. <strong>Il aurait echoue tous les jours
     * suivants</strong>, en accusant un code parfaitement correct.</p>
     *
     * <p>{@code isClosedAt(Instant)} existait deja et c'est la forme juste ;
     * {@code closedAt()} etait le seul chemin qui ne l'offrait pas. L'horloge est
     * desormais une DONNEE, jamais une lecture cachee -- c'est ce que signifie
     * « injecter une horloge » pour une entite JPA, qui ne peut pas recevoir de
     * dependance par construction.</p>
     */
    public Instant closedAt(Instant now) {
        return isClosedAt(now) ? endAt : null;
    }

    /**
     * Renseigne seulement quand le partenaire a signale un lieu lui-meme. Nul pour un
     * evenement dans un lieu deja connu de YeYamo.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "proposed_place_status", length = 20)
    private com.yeyamo_mobile.api.event_service.enums.ProposedPlaceStatus proposedPlaceStatus;

    @Column(name = "registered_count", nullable = false)
    private Integer registeredCount = 0;

    @Column(name = "is_virtual", nullable = false) private boolean virtual;

    @ElementCollection
    @CollectionTable(name = "event_accessible_countries", joinColumns = @JoinColumn(name = "event_id"))
    @Column(name = "country_code", length = 2)
    private java.util.Set<String> accessibleCountries = new java.util.HashSet<>();

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "countryCode", column = @Column(name = "country_code", length = 2)),
        @AttributeOverride(name = "adminLevel1Id", column = @Column(name = "admin_level_1_id")),
        @AttributeOverride(name = "adminLevel2Id", column = @Column(name = "admin_level_2_id")),
        @AttributeOverride(name = "cityId", column = @Column(name = "country_city_id")),
        @AttributeOverride(name = "localityId", column = @Column(name = "locality_id")),
        @AttributeOverride(name = "latitude", column = @Column(name = "latitude")),
        @AttributeOverride(name = "longitude", column = @Column(name = "longitude")),
        @AttributeOverride(name = "languageCode", column = @Column(name = "language_code", length = 10))
    })
    private GeographicFields geography;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    @jakarta.persistence.Version private long version;
}
