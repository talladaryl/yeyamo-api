package com.yeyamo_mobile.api.media_service.application;
import static org.junit.jupiter.api.Assertions.*;import java.awt.image.BufferedImage;import java.io.*;import java.util.*;import javax.imageio.ImageIO;import org.junit.jupiter.api.Test;
import com.yeyamo_mobile.api.media_service.application.port.*;import com.yeyamo_mobile.api.media_service.application.thumbnail.*;import com.yeyamo_mobile.api.media_service.domain.model.*;import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;
class MediaApplicationServiceTests{
 @Test void uploadStoresMetadataThumbnailAndEvents()throws Exception{MemoryRepository repo=new MemoryRepository();MemoryStorage storage=new MemoryStorage();List<String> events=new ArrayList<>();
  byte[] png=image();MediaApplicationService service=new MediaApplicationService(repo,storage,(e,m,c,a)->events.add(e),new MediaContentPolicy(100000,100000),List.of(new ImageThumbnailStrategy(100,100)));
  MediaAsset media=service.upload("user-1","photo.png","image/png",png,"Vue","post","p1","corr");
  assertEquals(MediaStatus.READY,media.getStatus());assertEquals(ThumbnailStatus.READY,media.getThumbnailStatus());assertNotNull(media.getThumbnailKey());
  assertEquals(List.of("media.uploaded","media.ready"),events);assertEquals(2,storage.data.size());}
 /**
  * A3 replaced the 409 on a duplicate by an idempotent reuse: re-posting a
  * video already published, to put it in a story, is an ordinary gesture.
  */
 @Test void duplicateIsReusedInsteadOfRejected()throws Exception{MemoryRepository repo=new MemoryRepository();MemoryStorage storage=new MemoryStorage();MediaApplicationService service=new MediaApplicationService(repo,storage,(a,b,c,d)->{},new MediaContentPolicy(100000,100000),List.of(new ImageThumbnailStrategy(100,100)));
  byte[] png=image();
  MediaApplicationService.UploadOutcome first=service.uploadWithOutcome("u","a.png","image/png",png,null,null,null,null,null,false,null,null,null,null,null,null);
  int keysAfterFirst=storage.data.size();
  MediaApplicationService.UploadOutcome second=service.uploadWithOutcome("u","b.png","image/png",png,null,null,null,null,null,false,null,null,null,null,null,null);
  assertTrue(first.created(),"the first upload creates");
  assertFalse(second.created(),"the second upload reuses");
  assertEquals(first.media().getId(),second.media().getId());
  assertEquals(1,repo.data.size(),"no second row");
  assertEquals(keysAfterFirst,storage.data.size(),"nothing written on reuse");}
 @Test void routesPublicImagesAndPrivateDocumentsWithExplicitStoragePrefixes()throws Exception{MemoryRepository repo=new MemoryRepository();MemoryStorage storage=new MemoryStorage();MediaApplicationService service=new MediaApplicationService(repo,storage,(a,b,c,d)->{},new MediaContentPolicy(100000,100000),List.of());
  byte[] png=image();MediaAsset image=service.upload("image-owner","photo.png","image/png",png,null,null,null,null);assertTrue(image.getStorageKey().startsWith("public/originals/"));
  byte[] pdf="%PDF-1.4\nprivate document".getBytes();MediaAsset document=service.upload("document-owner","id.pdf","application/pdf",pdf,null,null,null,null);assertTrue(document.getStorageKey().startsWith("private/originals/"));
  assertTrue(storage.data.keySet().stream().noneMatch(key->key.startsWith("public/")&&key.contains("id.pdf")));}
 private static byte[] image()throws Exception{BufferedImage i=new BufferedImage(20,10,BufferedImage.TYPE_INT_RGB);ByteArrayOutputStream o=new ByteArrayOutputStream();ImageIO.write(i,"png",o);return o.toByteArray();}
 static class MemoryRepository implements MediaRepository{Map<UUID,MediaAsset> data=new HashMap<>();public MediaAsset save(MediaAsset m){data.put(m.getId(),m);return m;}public Optional<MediaAsset> findById(UUID id){return Optional.ofNullable(data.get(id));}
  public boolean existsByChecksumAndOwnerId(String c,String o){return data.values().stream().anyMatch(m->m.getChecksum().equals(c)&&m.getOwnerId().equals(o)&&m.getStatus()!=MediaStatus.DELETED);}
  public Optional<MediaAsset> findActiveByChecksumAndOwnerId(String c,String o){return data.values().stream().filter(m->m.getChecksum().equals(c)&&m.getOwnerId().equals(o)&&m.getStatus()!=MediaStatus.DELETED).findFirst();}
 public java.util.List<MediaAsset> findWithFailedThumbnail(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,int limit){return stranded(type,com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus.FAILED,limit);}
 /** C3 M2.5. Les medias restes en PENDING, que le rattrapage reprend aussi. */
 public java.util.List<MediaAsset> findWithPendingThumbnail(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,int limit){return stranded(type,com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus.PENDING,limit);}
 /** C4 T1. Les miniatures enregistrees sous une cle que le magasin ne sert pas. */
 public java.util.List<MediaAsset> findWithUnservableThumbnail(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,String prefix,int limit){return data.values().stream().filter(m->m.getType()==type).filter(m->m.getStatus()==MediaStatus.READY).filter(m->m.getThumbnailKey()!=null&&!m.getThumbnailKey().startsWith(prefix)).limit(Math.max(1,limit)).toList();}
 private java.util.List<MediaAsset> stranded(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus thumbnail,int limit){return data.values().stream().filter(m->m.getType()==type).filter(m->m.getThumbnailStatus()==thumbnail).filter(m->m.getStatus()==MediaStatus.READY).limit(Math.max(1,limit)).toList();}}
  static class MemoryStorage implements ObjectStoragePort{Map<String,byte[]>data=new HashMap<>();public String store(String k,InputStream i,long l,String c){try{data.put(k,i.readAllBytes());return k;}catch(Exception e){throw new RuntimeException(e);}}
  public StoredObject open(String k){return new StoredObject(new ByteArrayInputStream(data.get(k)),data.get(k).length,"application/octet-stream");}public void delete(String k){data.remove(k);}
  public boolean exists(String k){return k!=null&&data.containsKey(k);}
  public void overwrite(String k,InputStream i,long l,String c){store(k,i,l,c);}}
}
