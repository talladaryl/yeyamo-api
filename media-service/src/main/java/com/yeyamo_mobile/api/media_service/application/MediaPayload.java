package com.yeyamo_mobile.api.media_service.application;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Les octets d'un envoi, sans dire ou ils sont (C3 M2.4).
 *
 * <p><strong>Le defaut corrige.</strong> {@code MediaController.upload} appelait
 * {@code file.getBytes()} : une video de 45 Mo occupait donc 45 Mio de tas avant
 * meme d'etre validee, aux cotes de son empreinte SHA-256 et de la copie que le
 * client HTTP de R2 en fait. Avec {@code -Xmx384m}, deux envois concurrents
 * suffisaient a serrer le tas -- et Docker tue le conteneur sans trace quand
 * c'est le conteneur qui est plein, pas le tas.</p>
 *
 * <p><strong>Pourquoi une abstraction plutot qu'un second chemin d'envoi.</strong>
 * Dupliquer {@code uploadWithOutcome} pour les videos aurait fait deux
 * implementations de l'idempotence, du quota et de la boite d'envoi, qui
 * divergeraient a la premiere correction. Ici le chemin reste unique : seule la
 * PROVENANCE des octets change.</p>
 *
 * <p><strong>Ce qui ne change pas.</strong> Le contrat de l'API, les codes
 * d'erreur, l'empreinte stockee et la deduplication sont identiques : une video
 * envoyee avant ce changement et renvoyee apres donne la meme empreinte, donc
 * toujours la reutilisation.</p>
 */
public sealed interface MediaPayload permits MediaPayload.InMemory, MediaPayload.OnDisk {

 /** La taille exacte du contenu, en octets. */
 long size();

 /** Les {@code max} premiers octets, pour la verification de la signature du fichier. */
 byte[] head(int max);

 /** Un flux de lecture depuis le debut. L'appelant le ferme. */
 InputStream open();

 /**
  * Le contenu entier en memoire.
  *
  * <p>N'est appele que par les chemins qui en ont besoin : le transcodage audio
  * et la fabrication SYNCHRONE d'une vignette, c'est-a-dire les images. Une
  * video differe sa vignette ({@code media.video.async-thumbnail}), donc ne
  * passe jamais ici.</p>
  */
 byte[] all();

 static MediaPayload of(byte[] bytes) {
  return new InMemory(bytes);
 }

 static MediaPayload of(File file) {
  return new OnDisk(file);
 }

 /** Les octets sont deja en memoire : images, audio, documents. */
 record InMemory(byte[] bytes) implements MediaPayload {
  public long size() { return bytes.length; }
  public byte[] head(int max) {
   int length = Math.min(max, bytes.length);
   byte[] head = new byte[length];
   System.arraycopy(bytes, 0, head, 0, length);
   return head;
  }
  public InputStream open() { return new ByteArrayInputStream(bytes); }
  public byte[] all() { return bytes; }
 }

 /** Les octets sont dans un fichier temporaire : les videos. */
 record OnDisk(File file) implements MediaPayload {
  private static final Logger LOG = LoggerFactory.getLogger(OnDisk.class);

  public long size() { return file.length(); }

  public byte[] head(int max) {
   byte[] head = new byte[max];
   try (InputStream in = new FileInputStream(file)) {
    int read = in.readNBytes(head, 0, max);
    if (read == max) return head;
    byte[] shorter = new byte[Math.max(0, read)];
    System.arraycopy(head, 0, shorter, 0, shorter.length);
    return shorter;
   } catch (IOException failure) {
    throw new UncheckedIOException(failure);
   }
  }

  public InputStream open() {
   try {
    return new FileInputStream(file);
   } catch (IOException failure) {
    throw new UncheckedIOException(failure);
   }
  }

  /**
   * Lit le fichier entier, et le dit.
   *
   * <p>Correct, mais c'est exactement ce que ce type existe pour eviter. Aucun
   * chemin de video n'y arrive tant que {@code media.video.async-thumbnail}
   * vaut vrai ; si le drapeau etait mis a faux, la trace le rendrait visible
   * au lieu de laisser la memoire remonter en silence.</p>
   */
  public byte[] all() {
   LOG.info("event=MEDIA_PAYLOAD_FULLY_READ bytes={} reason=synchronous-processing", file.length());
   try {
    return Files.readAllBytes(file.toPath());
   } catch (IOException failure) {
    throw new UncheckedIOException(failure);
   }
  }
 }
}
