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
 */
@Component
public class VideoThumbnailStrategy implements ThumbnailStrategy{
 private static final Logger log=LoggerFactory.getLogger(VideoThumbnailStrategy.class);
 private static final int MAX_LOGGED_STDERR=500;

 private final String executable;private final Duration timeout;

 public VideoThumbnailStrategy(@Value("${media.video.ffmpeg-path:ffmpeg}")String executable,@Value("${media.video.ffmpeg-timeout-seconds:20}")long seconds){this.executable=executable;timeout=Duration.ofSeconds(seconds);}

 public boolean supports(MediaType type){return type==MediaType.VIDEO;}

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
  try(java.io.InputStream merged=process.getInputStream()){
   // The stream is drained while the process runs: ffmpeg writing more than the
   // pipe buffer would otherwise block forever and only end on the timeout.
   byte[] captured=merged.readAllBytes();
   if(!process.waitFor(timeout.toSeconds(),TimeUnit.SECONDS)){
    process.destroyForcibly();
    throw new IllegalStateException("FFmpeg thumbnail timeout");
   }
   stderr=new String(captured,java.nio.charset.StandardCharsets.UTF_8);
  }
  long size;
  try{ size=Files.size(output); }catch(IOException missing){ size=0L; }
  if(process.exitValue()!=0||size==0L){
   return Attempt.failed(seek,process.exitValue(),size,stderr);
  }
  return Attempt.succeeded(new Thumbnail(Files.readAllBytes(output),"image/jpeg",null,null,null));
 }

 /** Seam for tests: overridden to simulate ffmpeg without installing it. */
 Process newProcess(List<String> command) throws IOException{
  return new ProcessBuilder(command).redirectErrorStream(true).start();
 }

 static List<String> command(String executable,Path input,Path output,String seek){
  return List.of(executable,"-hide_banner","-loglevel","error","-y",
    "-ss",seek,"-i",input.toString(),"-frames:v","1","-vf","scale=480:-2",output.toString());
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
