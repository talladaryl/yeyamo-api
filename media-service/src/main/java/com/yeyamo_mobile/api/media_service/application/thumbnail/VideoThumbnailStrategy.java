package com.yeyamo_mobile.api.media_service.application.thumbnail;
import java.io.IOException;import java.nio.file.*;import java.time.Duration;import java.util.List;import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;import org.springframework.stereotype.Component;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * Extracts one frame of a video as its thumbnail, by running ffmpeg.
 *
 * <p>The frame is taken one second in, because the very first frame of a phone
 * recording is often black. A clip shorter than one second yields nothing at
 * that offset, so the extraction is retried from the start before giving up.</p>
 *
 * <p>T2-D 3.1 : la vignette porte desormais les dimensions et la duree de la
 * VIDEO, lues par {@code ffprobe}. Elles valaient {@code null} depuis toujours,
 * ce qui privait le fil de tout moyen de cadrer une video.</p>
 */
@Component
public class VideoThumbnailStrategy implements ThumbnailStrategy{
 private static final Logger log=LoggerFactory.getLogger(VideoThumbnailStrategy.class);
 private static final int MAX_LOGGED_STDERR=500;

 private final String executable;private final Duration timeout;

 public VideoThumbnailStrategy(@Value("${media.video.ffmpeg-path:ffmpeg}")String executable,@Value("${media.video.ffmpeg-timeout-seconds:20}")long seconds){this.executable=executable;timeout=Duration.ofSeconds(seconds);}

 public boolean supports(MediaType type){return type==MediaType.VIDEO;}

 /**
  * La sonde ffprobe, injectee par mutateur (T2-D 3.1).
  *
  * <p>Par mutateur et {@code required = false} pour ne pas changer le
  * constructeur, dont les tests heritent. Absente, le comportement est celui
  * d'avant : une vignette sans dimensions, que le rattrapage completera.</p>
  */
 private com.yeyamo_mobile.api.media_service.application.VideoProbe probe;

 @org.springframework.beans.factory.annotation.Autowired(required=false)
 public void setProbe(com.yeyamo_mobile.api.media_service.application.VideoProbe value){this.probe=value;}

 public Thumbnail generate(byte[] original,String contentType){
  Path input=null;
  try{
   input=Files.createTempFile("yeyamo-video-",".bin");
   Files.write(input,original);
   return generate(input,contentType);
  }catch(IOException e){throw new IllegalStateException("Video thumbnail generation unavailable",e);}
  finally{
   try{if(input!=null)Files.deleteIfExists(input);}catch(Exception ignored){}
  }
 }

 /**
  * C3 M2.5. ffmpeg lit le fichier qu'on lui donne, sans detour par le tas.
  *
  * <p>C'etait deja le cas du processus : cette methode ecrivait le tableau recu
  * dans un fichier temporaire avant de lancer ffmpeg. Le tableau etait donc une
  * etape inutile -- et couteuse : pour une video de 45 Mo, 45 Mio de tas pour
  * {@code readAllBytes}, puis autant de copie a l'ecriture, sur un service limite
  * a 384 Mio de tas. Le fichier temporaire du contrôleur ou du rattrapage sert
  * directement d'entree.</p>
  *
  * <p>Le fichier appartient a l'appelant : cette methode ne le supprime pas.</p>
  */
 @Override public Thumbnail generate(Path input,String contentType){
  Path output=null;
  try{
   output=Files.createTempFile("yeyamo-thumb-",".jpg");

   // A clip shorter than the seek offset produces no frame at all, so fall
   // back to the first frame rather than reporting the video as unusable.
   Attempt first=extract(input,output,"00:00:01");
   if(first.produced())return first.thumbnail();
   log.warn("Video thumbnail retry at offset 0 after seek to 00:00:01 produced nothing: {}",first.summary());

   Attempt retry=extract(input,output,"0");
   if(retry.produced())return retry.thumbnail();
   log.warn("Video thumbnail generation failed at both offsets: {}",retry.summary());
   throw new IllegalStateException("FFmpeg could not generate video thumbnail");
  }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException("Video thumbnail interrupted",e);}
  catch(IllegalStateException e){throw e;}
  catch(Exception e){throw new IllegalStateException("Video thumbnail generation unavailable",e);}
  finally{
   try{if(output!=null)Files.deleteIfExists(output);}catch(Exception ignored){}
  }
 }

 /** One ffmpeg run at a given seek offset. Package-private so tests can drive it. */
 private Attempt extract(Path input,Path output,String seek) throws IOException,InterruptedException{
  Process process=newProcess(command(executable,input,output,seek));
  String stderr;
  try{
   // F0.3. Drainage sur un autre fil et delai respecte : voir
   // ProcessReaper.awaitWithOutput. Lire le tube ici revenait a attendre la mort
   // du processus AVANT de poser le delai, qui ne servait donc a rien.
   java.util.Optional<byte[]> captured=com.yeyamo_mobile.api.media_service
     .application.ProcessReaper.awaitWithOutput(process,timeout);
   if(captured.isEmpty()){
    throw new IllegalStateException("FFmpeg thumbnail timeout");
   }
   stderr=new String(captured.get(),java.nio.charset.StandardCharsets.UTF_8);
  }finally{
   // Le `finally` couvre aussi toute sortie par exception, ou un ffmpeg restait
   // vivant.
   com.yeyamo_mobile.api.media_service.application.ProcessReaper.reap(process);
  }
  long size;
  try{ size=Files.size(output); }catch(IOException missing){ size=0L; }
  if(process.exitValue()!=0||size==0L){
   return Attempt.failed(seek,process.exitValue(),size,stderr);
  }
  // T2-D 3.1. Les dimensions de la VIDEO, pas celles de la vignette.
  //
  // C'est ici que `null, null, null` se trouvait : aucune video n'avait donc
  // jamais ni largeur, ni hauteur, ni duree en base, et le fil ne pouvait pas
  // calculer son cadre. La sonde lit le fichier d'entree -- celui de la video --
  // et tient compte de sa rotation, comme l'orientation EXIF d'une photo.
  Integer width=null,height=null;Long durationMs=null;
  if(probe!=null){
   var measured=probe.probe(input);
   if(measured.isPresent()){width=measured.get().width();height=measured.get().height();durationMs=measured.get().durationMs();}
  }
  return Attempt.succeeded(new Thumbnail(Files.readAllBytes(output),"image/jpeg",width,height,durationMs));
 }

 /** Seam for tests: overridden to simulate ffmpeg without installing it. */
 Process newProcess(List<String> command) throws IOException{
  return new ProcessBuilder(command).redirectErrorStream(true).start();
 }

 /**
  * La commande d'extraction d'une image.
  *
  * <p>{@code -ss} avant {@code -i} : le positionnement est alors fait par
  * demultiplexage, donc en une fraction de seconde au lieu de decoder depuis le
  * debut.</p>
  *
  * <p>{@code scale=480:-2} : largeur 480, hauteur calculee au multiple de 2 le
  * plus proche. La PROPORTION REELLE est donc conservee -- une video verticale
  * en 9:16 donne une vignette verticale, pas un carre.</p>
  *
  * <p><strong>Partie 5 : {@code -map_metadata -1}.</strong> Sans lui, ffmpeg
  * recopie dans l'image les metadonnees GLOBALES de la video -- dont la position
  * de la prise de vue. La video, elle, est nettoyee a l'envoi par
  * {@code VideoMetadataScrubber} ; la vignette etait fabriquee a partir du fichier
  * d'origine et pouvait donc rendre la position que la video ne portait plus. Le
  * meme retrait, aux deux endroits, parce qu'un seul des deux ne suffit pas.</p>
  */
 static List<String> command(String executable,Path input,Path output,String seek){
  return List.of(executable,"-hide_banner","-loglevel","error","-y",
    "-ss",seek,"-i",input.toString(),"-frames:v","1","-map_metadata","-1","-vf","scale=480:-2",output.toString());
 }

 /** Outcome of one run: either a thumbnail, or enough detail to explain the failure. */
 record Attempt(Thumbnail thumbnail,String summary){
  boolean produced(){return thumbnail!=null;}
  static Attempt succeeded(Thumbnail thumbnail){return new Attempt(thumbnail,null);}
  static Attempt failed(String seek,int exitCode,long size,String stderr){
   String trimmed=stderr==null?"":stderr.strip();
   if(trimmed.length()>MAX_LOGGED_STDERR)trimmed=trimmed.substring(0,MAX_LOGGED_STDERR)+"…";
   return new Attempt(null,"seek="+seek+" exitCode="+exitCode+" outputBytes="+size+" stderr="+trimmed);
  }
 }
}
