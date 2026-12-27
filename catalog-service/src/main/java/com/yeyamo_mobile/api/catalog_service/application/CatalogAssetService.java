package com.yeyamo_mobile.api.catalog_service.application;

import java.text.Normalizer;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import com.yeyamo_mobile.api.catalog_service.application.port.CatalogOutboxPort;
import com.yeyamo_mobile.api.catalog_service.domain.model.*;
import com.yeyamo_mobile.api.catalog_service.domain.port.CatalogAssetRepository;
import com.yeyamo_mobile.shared.country.CountryConfigClient;
import com.yeyamo_mobile.shared.country.CountryConfigClient.CountryFeature;

@Service @Transactional
public class CatalogAssetService {
    private final CatalogAssetRepository repository;
    private final CatalogOutboxPort outbox;
    private final CountryConfigClient countries;
    public CatalogAssetService(CatalogAssetRepository repository,CatalogOutboxPort outbox){
        this(repository,outbox,null);
    }
    @Autowired public CatalogAssetService(CatalogAssetRepository repository,CatalogOutboxPort outbox,CountryConfigClient countries){
        this.repository=repository;this.outbox=outbox;this.countries=countries;
    }
    public CatalogAsset create(AssetType type,UUID ownerId,String name,String requestedSlug,String description,
            String categoryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,String correlationId,String actorId){
        return create(type, ownerId, name, requestedSlug, description, categoryCode, null, regionCode,
                city, district, address, latitude, longitude, correlationId, actorId);
    }
    public CatalogAsset create(AssetType type,UUID ownerId,String name,String requestedSlug,String description,
            String categoryCode,String countryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,String correlationId,String actorId){
        return create(type, ownerId, name, requestedSlug, description, categoryCode, countryCode, regionCode, city, district,
                address, latitude, longitude, null, null, null, null, null, null, null, null, null, null, correlationId, actorId);
    }
    public CatalogAsset create(AssetType type,UUID ownerId,String name,String requestedSlug,String description,
            String categoryCode,String countryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,List<UUID> mediaIds,Integer durationMinutes,String difficultyLevel,BigDecimal price,
            String currency,Integer capacityMin,Integer capacityMax,List<String> includedItems,List<String> excludedItems,UUID placeId,
            String correlationId,String actorId){
        validatePlaceCountry(type, countryCode);
        validateReferencedPlace(placeId);
        String slug=slug(requestedSlug,name);
        ensureSlug(slug,null);
        CatalogAsset asset=CatalogAsset.create(type,ownerId,"catalog",null,name,slug,description,
                categoryCode,countryCode,regionCode,city,district,address,new GeoPoint(latitude,longitude));
        asset.enrich(mediaIds,durationMinutes,difficultyLevel,price,currency,capacityMin,capacityMax,includedItems,excludedItems,placeId);
        CatalogAsset saved=repository.save(asset);
        outbox.append("catalog.asset.created",saved,correlationId,actorId);
        return saved;
    }
    public CatalogAsset update(UUID id,String name,String requestedSlug,String description,String categoryCode,
            String regionCode,String city,String district,String address,double latitude,double longitude,
            String correlationId,String actorId){
        return update(id, name, requestedSlug, description, categoryCode, null, regionCode, city, district,
                address, latitude, longitude, correlationId, actorId);
    }
    public CatalogAsset update(UUID id,String name,String requestedSlug,String description,String categoryCode,
            String countryCode,String regionCode,String city,String district,String address,double latitude,double longitude,
            String correlationId,String actorId){
        CatalogAsset current=getRequired(id);
        return update(id,name,requestedSlug,description,categoryCode,countryCode,regionCode,city,district,address,latitude,longitude,
                current.getMediaIds(),current.getDurationMinutes(),current.getDifficultyLevel(),current.getPrice(),current.getCurrency(),
                current.getCapacityMin(),current.getCapacityMax(),current.getIncludedItems(),current.getExcludedItems(),current.getPlaceId(),correlationId,actorId);
    }
    public CatalogAsset update(UUID id,String name,String requestedSlug,String description,String categoryCode,
            String countryCode,String regionCode,String city,String district,String address,double latitude,double longitude,
            List<UUID> mediaIds,Integer durationMinutes,String difficultyLevel,BigDecimal price,String currency,Integer capacityMin,
            Integer capacityMax,List<String> includedItems,List<String> excludedItems,UUID placeId,String correlationId,String actorId){
        CatalogAsset asset=getRequired(id);
        validatePlaceCountry(asset.getType(), countryCode == null ? asset.getCountryCode() : countryCode);
        validateReferencedPlace(placeId);
        String slug=slug(requestedSlug,name); ensureSlug(slug,id);
        asset.update(name,slug,description,categoryCode,countryCode,regionCode,city,district,address,
                new GeoPoint(latitude,longitude));
        asset.enrich(mediaIds,durationMinutes,difficultyLevel,price,currency,capacityMin,capacityMax,includedItems,excludedItems,placeId);
        CatalogAsset saved=repository.save(asset);
        outbox.append("catalog.asset.updated",saved,correlationId,actorId);
        return saved;
    }
    /**
     * L'actif, quel que soit son statut (T2-B, STRIDE de la phase 1).
     *
     * <p>{@link #get} exige {@code PUBLISHED} : il sert la lecture publique. Le
     * controle de propriete, lui, doit pouvoir lire un brouillon -- c'est
     * justement sur un brouillon qu'on change un statut.</p>
     */
    @Transactional(readOnly=true) public CatalogAsset forOwnershipCheck(UUID id){return getRequired(id);}

    public CatalogAsset changeStatus(UUID id,AssetStatus status,String correlationId,String actorId){
        CatalogAsset asset=getRequired(id); asset.changeStatus(status);
        CatalogAsset saved=repository.save(asset);
        outbox.append("catalog.asset.status_changed",saved,correlationId,actorId);
        return saved;
    }
    public void delete(UUID id,String correlationId,String actorId){
        CatalogAsset asset=getRequired(id);asset.delete();CatalogAsset saved=repository.save(asset);
        outbox.append("catalog.asset.deleted",saved,correlationId,actorId);
    }
    public CatalogAsset synchronizeLegacyPlace(String externalId,UUID ownerId,String name,String requestedSlug,
            String description,String categoryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,AssetStatus status,String correlationId){
        return synchronizeLegacyPlace(externalId, ownerId, name, requestedSlug, description, categoryCode, null,
                regionCode, city, district, address, latitude, longitude, status, correlationId);
    }
    public CatalogAsset synchronizeLegacyPlace(String externalId,UUID ownerId,String name,String requestedSlug,
            String description,String categoryCode,String countryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,AssetStatus status,String correlationId){
        return synchronizeLegacyPlace(externalId, ownerId, name, requestedSlug, description, categoryCode, countryCode,
                regionCode, city, district, address, latitude, longitude, status, null, correlationId);
    }
    /**
     * La synchronisation d'un lieu, galerie comprise (P2 d).
     *
     * <p>La galerie d'un lieu ne traversait pas la chaine : {@code place_media}
     * restait chez place-service, {@code catalog_asset_media} restait vide pour
     * tout actif de source {@code place-service}, et
     * {@code discovery_documents.cover_media_id} restait nul. Aucune carte
     * d'Explorer n'a jamais eu d'image de lieu.</p>
     *
     * <p>{@code mediaIds} nul = l'evenement ne parle pas de medias, on ne touche a
     * rien. Liste vide = le proprietaire a retire ses photos.</p>
     */
    public CatalogAsset synchronizeLegacyPlace(String externalId,UUID ownerId,String name,String requestedSlug,
            String description,String categoryCode,String countryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,AssetStatus status,List<UUID> mediaIds,String correlationId){
        return synchronizeExternalAsset("place-service",externalId,AssetType.PLACE,ownerId,name,requestedSlug,
                description,categoryCode,countryCode,regionCode,city,district,address,latitude,longitude,status,mediaIds,correlationId,"place-service");
    }
    public CatalogAsset synchronizeExternalAsset(String source,String externalId,AssetType type,UUID ownerId,String name,String requestedSlug,
            String description,String categoryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,AssetStatus status,String correlationId,String actorId){
        return synchronizeExternalAsset(source, externalId, type, ownerId, name, requestedSlug, description, categoryCode,
                null, regionCode, city, district, address, latitude, longitude, status, correlationId, actorId);
    }
    public CatalogAsset synchronizeExternalAsset(String source,String externalId,AssetType type,UUID ownerId,String name,String requestedSlug,
            String description,String categoryCode,String countryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,AssetStatus status,String correlationId,String actorId){
        return synchronizeExternalAsset(source, externalId, type, ownerId, name, requestedSlug, description,
                categoryCode, countryCode, regionCode, city, district, address, latitude, longitude, status, null,
                correlationId, actorId);
    }
    public CatalogAsset synchronizeExternalAsset(String source,String externalId,AssetType type,UUID ownerId,String name,String requestedSlug,
            String description,String categoryCode,String countryCode,String regionCode,String city,String district,String address,
            double latitude,double longitude,AssetStatus status,List<UUID> mediaIds,String correlationId,String actorId){
        if(source==null||source.isBlank()||externalId==null||externalId.isBlank())throw new CatalogException("INVALID_EXTERNAL_ASSET","source and externalId are required");
        CatalogAsset asset=repository.findBySourceAndExternalId(source,externalId).orElse(null);
        String desiredSlug=slug(requestedSlug,name);
        if(asset==null){
            if(repository.existsBySlugAndIdNot(desiredSlug,new UUID(0,0))) desiredSlug=desiredSlug+"-"+shortSuffix(externalId);
            asset=CatalogAsset.create(type,ownerId,source,externalId,name,desiredSlug,
                    description,categoryCode,countryCode,regionCode,city,district,address,new GeoPoint(latitude,longitude));
        }else{
            /*
             * P1 b. Le meme garde-fou qu'a la creation, qui manquait ici.
             *
             * <p>La branche de creation suffixe le slug quand il est deja pris ;
             * celle-ci l'ecrivait SANS rien verifier. Deux lieux dont les noms se
             * normalisent pareil -- ou un lieu renomme comme un autre -- faisaient
             * donc violer la contrainte d'unicite de {@code catalog_assets.slug} au
             * `flush`. La transaction du consommateur etant rejetee en bloc, le
             * message etait rejoue sans fin : le STATUT du lieu n'arrivait jamais
             * au catalogue, et son document de decouverte restait fige dans l'etat
             * de sa creation. C'est le seul chemin, dans ce service, qui pouvait
             * figer un statut sans laisser d'erreur applicative.</p>
             *
             * <p>Le suffixe est deterministe (les huit premiers caracteres de
             * l'identifiant d'origine) : rejoue, il produit le meme slug, donc
             * l'operation reste idempotente.</p>
             */
            if(repository.existsBySlugAndIdNot(desiredSlug,asset.getId())) desiredSlug=desiredSlug+"-"+shortSuffix(externalId);
            asset.update(name,desiredSlug,description,categoryCode,countryCode,regionCode,city,district,address,
                    new GeoPoint(latitude,longitude));
        }
        // P2 d. La galerie du proprietaire, et rien d'autre : voir
        // `CatalogAsset.synchronizeMedia`.
        asset.synchronizeMedia(mediaIds);
        asset.synchronizeStatus(status);
        CatalogAsset saved=repository.save(asset);
        outbox.append("catalog.asset.synchronized",saved,correlationId,actorId);
        return saved;
    }
    @Transactional(readOnly=true) public CatalogAsset get(UUID id){CatalogAsset asset=getRequired(id);if(asset.getStatus()!=AssetStatus.PUBLISHED)throw new CatalogException("CATALOG_ASSET_NOT_FOUND","Catalog asset not found");return asset;}
    @Transactional(readOnly=true) public CatalogAsset getForManagement(UUID id){return getRequired(id);}
    @Transactional(readOnly=true) public CatalogAsset getBySlug(String slug){
        return repository.findBySlug(slug).filter(a->a.getStatus()==AssetStatus.PUBLISHED)
                .orElseThrow(()->new CatalogException("CATALOG_ASSET_NOT_FOUND","Catalog asset not found"));
    }
    @Transactional(readOnly=true) public List<CatalogAsset> search(AssetType type,String region,String category,String q,int limit){
        return repository.search(AssetStatus.PUBLISHED,type,region,category,q,Math.max(1,Math.min(limit,100)));
    }
    @Transactional(readOnly=true) public List<CatalogAsset> nearby(double lat,double lng,double radiusKm,
            AssetType type,String category,int limit){
        if(radiusKm<=0||radiusKm>100)throw new CatalogException("INVALID_RADIUS","radiusKm must be between 0 and 100");
        return repository.findNearby(lat,lng,radiusKm*1000,type,category,Math.max(1,Math.min(limit,100)));
    }
    private CatalogAsset getRequired(UUID id){return repository.findById(id)
            .orElseThrow(()->new CatalogException("CATALOG_ASSET_NOT_FOUND","Catalog asset not found"));}
    private void ensureSlug(String slug,UUID id){
        if(repository.existsBySlugAndIdNot(slug,id==null?new UUID(0,0):id))
            throw new CatalogException("CATALOG_SLUG_EXISTS","Catalog slug already exists");
    }
    private String slug(String requested,String name){
        String value=requested==null||requested.isBlank()?name:requested;
        String normalized=Normalizer.normalize(value,Normalizer.Form.NFD).replaceAll("\\p{M}","")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","-").replaceAll("(^-|-$)","");
        if(normalized.isBlank())throw new CatalogException("INVALID_SLUG","A valid slug is required");
        return normalized;
    }
    private String shortSuffix(String value){String normalized=value.replaceAll("[^A-Za-z0-9]","").toLowerCase(Locale.ROOT);return normalized.substring(0,Math.min(8,normalized.length()));}
    private void validatePlaceCountry(AssetType type, String countryCode){
        if(type != AssetType.PLACE) return;
        if(countryCode == null || countryCode.isBlank()) throw new CatalogException("COUNTRY_REQUIRED","countryCode is required for a place");
        if(countries == null) throw new CatalogException("COUNTRY_CONFIGURATION_UNAVAILABLE","Country validation is required for a place");
        try { countries.validateAnyFeature(countryCode, java.util.List.of(CountryFeature.CONTENT_PUBLISHING, CountryFeature.PLACE_PUBLISHING)); }
        catch(CountryConfigClient.CountryConfigException exception){ throw new CatalogException("COUNTRY_CONFIGURATION_REJECTED",exception.getMessage()); }
    }
    private void validateReferencedPlace(UUID placeId) {
        if (placeId == null) return;
        CatalogAsset place = repository.findBySourceAndExternalId("place-service", placeId.toString())
                .orElseThrow(() -> new CatalogException("PLACE_NOT_AVAILABLE", "Referenced place does not exist or is not active"));
        if (place.getStatus() != AssetStatus.PUBLISHED)
            throw new CatalogException("PLACE_NOT_AVAILABLE", "Referenced place does not exist or is not active");
    }
}
