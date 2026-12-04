package com.yeyamo_mobile.api.media_service.application.thumbnail;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
public interface ThumbnailStrategy{
 boolean supports(MediaType type);
 Thumbnail generate(byte[] original,String contentType);

 /**
  * La meme vignette, a partir d'un fichier deja sur disque (C3 M2.5).
  *
  * <p>Le defaut lit le fichier, ce qui convient aux images -- bornees a 10 Mio et
  * decodees en memoire de toute facon. {@link VideoThumbnailStrategy} le redefinit :
  * il reecrivait le tableau recu dans un fichier temporaire pour appeler ffmpeg,
  * donc une video de 45 Mo traversait le tas pour rien, deux fois. Avec
  * {@code -Xmx384m}, c'est ce pic-la qui tuait la JVM -- et un media reste alors en
  * {@code PENDING}, parce que la tache differee meurt avec elle.</p>
  */
 default Thumbnail generate(Path original,String contentType){
  try{
   return generate(Files.readAllBytes(original),contentType);
  }catch(IOException failure){
   throw new UncheckedIOException(failure);
  }
 }

 record Thumbnail(byte[] bytes,String contentType,Integer width,Integer height,Long durationMs){}
}
