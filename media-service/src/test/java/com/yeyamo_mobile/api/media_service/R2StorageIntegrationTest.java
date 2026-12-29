package com.yeyamo_mobile.api.media_service;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;

/**
 * La livraison depuis R2. {@code media.video.async-thumbnail=false} y est volontaire :
 * la vignette differee d'une video part sur un fil virtuel apres la validation de la
 * transaction, donc sa lecture de l'original peut arriver chez WireMock APRES le
 * {@code resetAll()} du test suivant et faussait son comptage de requetes. Ce test
 * porte sur la livraison, pas sur les vignettes ; le chemin differe a ses propres tests
 * ({@code DeferredVideoThumbnailTest}), avec un repartiteur synchrone.
 */
@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.TestPropertySource(properties="media.video.async-thumbnail=false")
class R2StorageIntegrationTest {
 private static final WireMockServer r2=new WireMockServer(wireMockConfig().dynamicPort());
 static {r2.start();}
 @Autowired private MockMvc mockMvc;
 @Autowired private ObjectMapper objectMapper;

 @BeforeAll static void start(){}
 @AfterAll static void stop(){if(r2!=null)r2.stop();}
 @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("r2.endpoint-override",r2::baseUrl);}
 @BeforeEach void reset() throws Exception {
  r2.resetAll();
  // The S3 SDK validates a returned ETag against the uploaded bytes.  The
  // generated key is intentionally random, so this WireMock contract leaves
  // the ETag out rather than returning the PNG checksum for every MIME type.
  // Real R2 returns the checksum for the actual object.
  r2.stubFor(put(urlPathMatching("/yeyamo-test-public/thumbnails/.*")).atPriority(1).willReturn(aResponse().withStatus(200)));
  r2.stubFor(put(urlPathMatching("/yeyamo-test-public/.*")).atPriority(2).willReturn(aResponse().withStatus(200)));
 }

 @Test void shouldUploadMediaToR2AndReturnId() throws Exception {
  String body=mockMvc.perform(upload("r2-upload-user"))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNotEmpty()).andReturn().getResponse().getContentAsString();
  UUID id=UUID.fromString(objectMapper.readTree(body).path("id").asText());
  r2.verify(putRequestedFor(urlPathMatching("/yeyamo-test-public/.*")));
  org.junit.jupiter.api.Assertions.assertNotNull(id);
 }

 /**
  * F2.3 a CHANGE ce que ce test doit asserter, et c'est une amelioration.
  *
  * <p>Les deux images sont toujours creees. La troisieme, elle, n'est PAS une
  * video : {@code mp4()} rend treize octets -- un en-tete {@code ftypisom} et rien
  * d'autre. ffprobe ne sait pas la lire, ffmpeg ne sait pas la remuxer, donc le
  * nettoyage des metadonnees echoue.</p>
  *
  * <p>Avant F2.3, cet echec RENDAIT l'original : le faux fichier etait stocke et
  * servi, et ce test l'asseyait en attendant un 201. C'etait le comportement
  * fautif -- celui qui, sur une vraie video, laissait passer la position de la
  * prise de vue. Desormais l'envoi est refuse.</p>
  *
  * <p>Le 400 prouve toujours ce que ce test cherche a prouver : la requete
  * multipart a bien ete ROUTEE vers la methode du controleur. Un mauvais routage
  * rendrait 415, pas 400 -- c'est d'ailleurs ce que verifie le test suivant.</p>
  */
 @Test void shouldAcceptJpegPngAndMp4MultipartContracts() throws Exception {
  assertCreated(upload("multipart-jpeg-user","cover.jpg","image/jpeg",jpeg()));
  assertCreated(upload("multipart-png-user","cover.png","image/png",png()));
  mockMvc.perform(upload("multipart-mp4-user","clip.mp4","video/mp4",mp4()))
   .andExpect(status().isBadRequest())
   .andExpect(jsonPath("$.code").value("VIDEO_PROCESSING_FAILED"));
 }

 @Test void shouldRejectJsonBeforeTheMultipartControllerMethodIsSelected() throws Exception {
  mockMvc.perform(post("/api/v1/media").with(user("wrong-content-type-user"))
    .contentType(MediaType.APPLICATION_JSON).content("{}"))
   .andExpect(status().isUnsupportedMediaType());
 }

 /**
  * Since A1 (RAPPORT_14 §2), an object held in R2 is delivered by redirecting
  * the client to a short-lived presigned URL instead of streaming the bytes
  * through this service. The assertion that the service returned the body is
  * therefore replaced by its successor contract — and by the stronger claim
  * that the bytes never transit the service at all.
  */
 @Test void shouldRedirectMediaContentToAPresignedR2Url() throws Exception {
  String body=mockMvc.perform(upload("r2-content-user")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  UUID id=UUID.fromString(objectMapper.readTree(body).path("id").asText());
  byte[] bytes=png();
  r2.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/yeyamo-test-public/.*")).willReturn(aResponse().withStatus(200)
   .withHeader("Content-Type","image/png").withHeader("Content-Length",String.valueOf(bytes.length)).withBody(bytes)));

  String location=mockMvc.perform(get("/api/v1/media/{id}/content",id))
   .andExpect(status().isFound())
   .andExpect(content().string(""))
   .andReturn().getResponse().getHeader("Location");

  org.junit.jupiter.api.Assertions.assertNotNull(location,"a redirect must carry a Location");
  org.junit.jupiter.api.Assertions.assertTrue(location.startsWith(r2.baseUrl()+"/yeyamo-test-public/"),
   "the client must be sent to the bucket that holds the object");
  org.junit.jupiter.api.Assertions.assertTrue(location.contains("X-Amz-Signature="),
   "the URL must be signed, otherwise a private bucket would refuse it");
  // The point of the redirect: media bytes no longer flow through this service.
  r2.verify(0,com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathMatching("/yeyamo-test-public/.*")));
 }

 /**
  * Keeps the pre-A1 contract covered: with {@code media.delivery.redirect-enabled=false}
  * — the documented escape hatch for debugging a delivery problem — the bytes
  * are fetched from R2 and streamed by this service, exactly as before.
  */
 @org.junit.jupiter.api.Nested
 @SpringBootTest
 @AutoConfigureMockMvc
 @org.springframework.test.context.TestPropertySource(properties={
   "media.delivery.redirect-enabled=false","media.video.async-thumbnail=false"})
 class WhenRedirectsAreDisabled {
  @Autowired private MockMvc nestedMockMvc;
  @Autowired private ObjectMapper nestedObjectMapper;

  @Test void streamsMediaContentFromR2() throws Exception {
   String body=nestedMockMvc.perform(upload("r2-stream-user")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
   UUID id=UUID.fromString(nestedObjectMapper.readTree(body).path("id").asText());
   byte[] bytes=png();
   r2.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/yeyamo-test-public/.*")).willReturn(aResponse().withStatus(200)
    .withHeader("Content-Type","image/png").withHeader("Content-Length",String.valueOf(bytes.length)).withBody(bytes)));
   nestedMockMvc.perform(get("/api/v1/media/{id}/content",id))
    .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(bytes));
  }
 }

 @Test void shouldRejectUploadOnR2Failure() throws Exception {
  r2.resetAll();
  r2.stubFor(put(urlPathMatching("/yeyamo-test-public/.*")).willReturn(aResponse().withStatus(503).withBody("R2 unavailable")));
  mockMvc.perform(upload("r2-failure-user"))
   .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STORAGE_UNAVAILABLE"));
 }

 private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload(String owner) throws Exception {
  return multipart("/api/v1/media").file(new MockMultipartFile("file","cover.png","image/png",png())).with(user(owner));
 }
 private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload(String owner,String filename,String type,byte[] bytes) {
  return multipart("/api/v1/media").file(new MockMultipartFile("file",filename,type,bytes)).with(user(owner));
 }
 private void assertCreated(org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder request) throws Exception {
  mockMvc.perform(request).andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNotEmpty());
 }
 private static byte[] png() throws Exception {BufferedImage image=new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB);ByteArrayOutputStream output=new ByteArrayOutputStream();ImageIO.write(image,"png",output);return output.toByteArray();}
 private static byte[] jpeg() throws Exception {BufferedImage image=new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB);ByteArrayOutputStream output=new ByteArrayOutputStream();ImageIO.write(image,"jpeg",output);return output.toByteArray();}
 private static byte[] mp4(){return new byte[]{0,0,0,20,'f','t','y','p','i','s','o','m',0};}
}
