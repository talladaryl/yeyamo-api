package com.yeyamo_mobile.api.place_service.models;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.domain.Persistable;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.util.GeoHashUtil;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Un lieu.
 *
 * <p><strong>G0.1 — l'identifiant est ASSIGNE, pas genere.</strong> Il l'a
 * toujours ete en fait : {@code V1__create_legacy_place_schema.sql:25} declare
 * {@code id UUID PRIMARY KEY} <strong>sans</strong> {@code DEFAULT}, donc la base
 * n'en fabrique aucun, et les deux chemins de creation le posent eux-memes --
 * {@code PlaceService:361}, parce que le suffixe de slug deterministe de F0.2 en
 * derive, et {@code PlaceProposalIntake:128}. Seule l'annotation disait le
 * contraire.</p>
 *
 * <p><strong>Ce que cette contradiction coutait.</strong> Spring Data voyait un
 * identifiant non nul, concluait « pas neuve » et appelait {@code merge} ;
 * Hibernate 7.4 ne trouvait pas la ligne, constatait qu'un identifiant GENERE ne
 * peut pas avoir ete pose a la main, et levait {@code StaleObjectStateException}.
 * {@code POST /places} rendait donc 500 — R18, R19, R20 de la recette du 30/12.
 * La ligne fautive de {@code PlaceService} date du 29/12 (commit {@code 2ad3ec27},
 * l'idempotence de la creation) : c'est exactement la veille, et cela explique
 * que les lieux crees jusqu'au 28/12 existent.</p>
 */
@Entity
@Table(name = "places")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Place implements Persistable<UUID> {

    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(), 4326);

    /*
     * PAS de @GeneratedValue : voir l'en-tete de la classe. La colonne n'a pas de
     * valeur par defaut en base, donc l'identifiant DOIT venir du code.
     */
    @Id
    private UUID id;

    /**
     * Neuf tant qu'il n'a pas ete ecrit ni relu.
     *
     * <p>{@code @Transient} : hors base. Il dit a Spring Data d'appeler
     * {@code persist} au lieu de {@code merge}, ce qui evite a la fois
     * l'exception et le {@code SELECT} inutile que {@code merge} declenche. Une
     * mise a jour de lieu, elle, part d'une entite RELUE : {@code @PostLoad}
     * remet le drapeau a faux, et le chemin reste le {@code merge} d'avant.</p>
     */
    @Transient
    private boolean fresh = true;

    @Override
    public boolean isNew() {
        return fresh;
    }

    @PostPersist
    @PostLoad
    void written() {
        fresh = false;
    }

    @Column(name = "partner_id")
    private UUID partnerId;

    /**
     * La cle de tentative envoyee par le client (F0.2).
     *
     * <p>Portee par la ligne, et unique avec {@code partner_id} : deux partenaires
     * peuvent envoyer la meme chaine sans se gener. Nulle pour les lieux crees
     * avant ce changement et pour ceux que la route d'administration importe --
     * PostgreSQL traitant deux NULL comme distincts dans un index unique, ils ne
     * se genent pas entre eux.</p>
     */
    @Column(name = "idempotency_key", length = 120)
    private String idempotencyKey;

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private PlaceCategory category;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "region_id", nullable = false)
    private Region region;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "city_id_uuid", nullable = false)
    private City city;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "district_id")
    private District district;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Column(columnDefinition = "geometry(Point,4326)")
    private Point location;

    private String geohash;

    /** Existing V4 schema field; now projected for canonical places created from suggestions. */
    @Column(name = "country_code", length = 2)
    private String countryCode;

    private String address;

    private String phone;

    private String website;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PlaceStatus status = PlaceStatus.DRAFT;

    @Column(nullable = false)
    private boolean verified;

    /**
     * Le partenaire qui a signale ce lieu depuis son evenement, s'il y en a un.
     * Signaler n'est pas posseder : {@link #claimed} reste faux.
     */
    @Column(name = "proposed_by_partner_id")
    private UUID proposedByPartnerId;

    /**
     * Faux pour un lieu propose et non encore revendique par son exploitant. Vrai
     * par defaut, pour que les lieux existants gardent leur comportement.
     */
    @Column(nullable = false)
    private boolean claimed = true;

    /** D'ou vient ce lieu : {@code PARTNER_EVENT}, {@code ADMIN}, {@code SUGGESTION}, {@code IMPORT}. */
    @Column(length = 40)
    private String source;

    @OneToMany(mappedBy = "place", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PlaceMedia> media = new ArrayList<>();

    @OneToMany(mappedBy = "place", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PlaceSchedule> schedules = new ArrayList<>();

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void syncGeoFields() {
        if (latitude != null && longitude != null) {
            location = GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude));
            geohash = GeoHashUtil.encode(latitude, longitude, 12);
        }
    }
}
