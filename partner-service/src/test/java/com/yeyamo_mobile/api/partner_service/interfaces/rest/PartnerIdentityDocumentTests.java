package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.SpringPartnerDocumentRepository;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.SpringPartnerRepository;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;

/**
 * Le parcours complet de la piece d'identite du responsable : choix du type de piece,
 * faces, remplacement, verrou du dossier et acces de l'administrateur.
 */
@SpringBootTest
class PartnerIdentityDocumentTests {


    @Autowired private WebApplicationContext context;
    @Autowired private SpringPartnerRepository partners;
    @Autowired private SpringPartnerDocumentRepository documents;
    @Autowired private ObjectMapper mapper;

    private MockMvc mvc;
    private ListAppender<ILoggingEvent> logs;
    private Logger root;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(SecurityMockMvcConfigurers.springSecurity()).build();
        documents.deleteAll();
        partners.deleteAll();
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        logs = new ListAppender<>();
        logs.start();
        root.setLevel(Level.INFO);
        root.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        root.detachAppender(logs);
    }

    // ---------------------------------------------------------------- parcours

    @Test
    @DisplayName("Carte nationale : recto puis verso, la soumission est acceptee")
    void nationalIdCardWithBothSidesCanBeSubmitted() throws Exception {
        createPartner("owner-card");
        upload("owner-card", "NATIONAL_ID_CARD", "FRONT", jpeg(2048)).andExpect(status().isCreated());
        upload("owner-card", "NATIONAL_ID_CARD", "BACK", jpeg(2048)).andExpect(status().isCreated());

        mvc.perform(post("/api/v1/partners/me/submit").with(owner("owner-card")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty());
    }

    @Test
    @DisplayName("Passeport : la page d'identite seule suffit")
    void passportWithIdentityPageCanBeSubmitted() throws Exception {
        createPartner("owner-passport");
        upload("owner-passport", "PASSPORT", "FRONT", png(2048)).andExpect(status().isCreated());

        mvc.perform(post("/api/v1/partners/me/submit").with(owner("owner-passport")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));
    }

    @Test
    @DisplayName("Un passeport n'a pas de verso")
    void passportRejectsBackSide() throws Exception {
        createPartner("owner-back");
        upload("owner-back", "PASSPORT", "BACK", jpeg(1024))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PARTNER_DOCUMENT_SIDE_INVALID"));
    }

    @Test
    @DisplayName("Le type de piece et la face sont obligatoires")
    void identityRequiresKindAndSide() throws Exception {
        createPartner("owner-kind");
        mvc.perform(identityUpload(jpeg(1024)).param("type", "OWNER_IDENTITY").with(owner("owner-kind")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PARTNER_DOCUMENT_KIND_REQUIRED"));
        mvc.perform(identityUpload(jpeg(1024)).param("type", "OWNER_IDENTITY")
                        .param("identityKind", "NATIONAL_ID_CARD").with(owner("owner-kind")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PARTNER_DOCUMENT_SIDE_REQUIRED"));
    }

    @Test
    @DisplayName("Carte sans verso : la soumission dit quelle face manque")
    void missingBackSideIsReported() throws Exception {
        createPartner("owner-missing");
        upload("owner-missing", "NATIONAL_ID_CARD", "FRONT", jpeg(1024)).andExpect(status().isCreated());

        mvc.perform(post("/api/v1/partners/me/submit").with(owner("owner-missing")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PARTNER_DOCUMENTS_MISSING"))
                .andExpect(jsonPath("$.details.missing[0]").value("OWNER_IDENTITY:NATIONAL_ID_CARD:BACK"));
    }

    @Test
    @DisplayName("Aucune piece : la soumission dit laquelle manque")
    void missingIdentityIsReported() throws Exception {
        createPartner("owner-none");
        mvc.perform(post("/api/v1/partners/me/submit").with(owner("owner-none")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.missing[0]").value("OWNER_IDENTITY"));
    }

    @Test
    @DisplayName("Passer de la carte au passeport retire les deux faces de la carte")
    void switchingKindDiscardsTheOtherKind() throws Exception {
        UUID partnerId = createPartner("owner-switch");
        upload("owner-switch", "NATIONAL_ID_CARD", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        upload("owner-switch", "NATIONAL_ID_CARD", "BACK", jpeg(1024)).andExpect(status().isCreated());
        assertThat(documents.findByPartnerIdOrderByUploadedAtDesc(partnerId)).hasSize(2);

        upload("owner-switch", "PASSPORT", "FRONT", jpeg(1024)).andExpect(status().isCreated());

        var remaining = documents.findByPartnerIdOrderByUploadedAtDesc(partnerId);
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).getIdentityKind().name()).isEqualTo("PASSPORT");
    }

    @Test
    @DisplayName("Redeposer un recto remplace l'ancien")
    void uploadingTheSameSideReplacesIt() throws Exception {
        UUID partnerId = createPartner("owner-replace");
        upload("owner-replace", "NATIONAL_ID_CARD", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        String first = documents.findByPartnerIdOrderByUploadedAtDesc(partnerId).get(0).getStorageKey();

        upload("owner-replace", "NATIONAL_ID_CARD", "FRONT", jpeg(2048)).andExpect(status().isCreated());

        var remaining = documents.findByPartnerIdOrderByUploadedAtDesc(partnerId);
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).getStorageKey()).isNotEqualTo(first);
        assertThat(remaining.get(0).getSizeBytes()).isEqualTo(2048);
    }

    // ------------------------------------------------------- validation fichier

    @Test
    @DisplayName("Un fichier qui n'est pas une photo est refuse malgre son Content-Type")
    void wrongMagicBytesAreRejected() throws Exception {
        createPartner("owner-magic");
        byte[] disguised = "%PDF-1.7 ceci n'est pas une photo".getBytes(StandardCharsets.UTF_8);
        upload("owner-magic", "NATIONAL_ID_CARD", "FRONT", disguised)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PARTNER_DOCUMENT_TYPE_UNSUPPORTED"));
    }

    @Test
    @DisplayName("Au-dela de 8 Mio la photo est refusee")
    void oversizedPhotoIsRejected() throws Exception {
        createPartner("owner-size");
        upload("owner-size", "NATIONAL_ID_CARD", "FRONT", jpeg(8 * 1024 * 1024 + 1))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PARTNER_DOCUMENT_TOO_LARGE"));
    }

    @Test
    @DisplayName("Exactement 8 Mio passe")
    void exactlyEightMebibytesIsAccepted() throws Exception {
        createPartner("owner-limit");
        upload("owner-limit", "NATIONAL_ID_CARD", "FRONT", jpeg(8 * 1024 * 1024)).andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------ verrou

    @Test
    @DisplayName("Un dossier parti en examen refuse toute piece")
    void submittedDossierIsLocked() throws Exception {
        UUID partnerId = createPartner("owner-locked");
        upload("owner-locked", "PASSPORT", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/partners/me/submit").with(owner("owner-locked"))).andExpect(status().isOk());

        upload("owner-locked", "PASSPORT", "FRONT", jpeg(1024))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARTNER_DOSSIER_LOCKED"));

        UUID documentId = documents.findByPartnerIdOrderByUploadedAtDesc(partnerId).get(0).getId();
        mvc.perform(delete("/api/v1/partners/me/documents/" + documentId).with(owner("owner-locked")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARTNER_DOSSIER_LOCKED"));
    }

    // ----------------------------------------------------------- cloisonnement

    @Test
    @DisplayName("Un partenaire ne voit ni ne retire les pieces d'un autre")
    void documentsAreScopedToTheirOwner() throws Exception {
        UUID otherId = createPartner("owner-a");
        upload("owner-a", "PASSPORT", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        UUID otherDocument = documents.findByPartnerIdOrderByUploadedAtDesc(otherId).get(0).getId();

        createPartner("owner-b");
        mvc.perform(get("/api/v1/partners/me/documents").with(owner("owner-b")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete("/api/v1/partners/me/documents/" + otherDocument).with(owner("owner-b")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Le SUPPORT n'ouvre pas une piece d'identite")
    void supportCannotOpenIdentityDocuments() throws Exception {
        UUID partnerId = createPartner("owner-support");
        upload("owner-support", "PASSPORT", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        UUID documentId = documents.findByPartnerIdOrderByUploadedAtDesc(partnerId).get(0).getId();

        mvc.perform(get("/api/v1/admin/partners/" + partnerId + "/kyc/documents/" + documentId).with(staff("SUPPORT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/partners/" + partnerId + "/kyc").with(staff("SUPPORT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Une piece ne s'ouvre pas sous l'identifiant d'un autre partenaire")
    void documentMustBelongToThePartner() throws Exception {
        UUID ownerId = createPartner("owner-x");
        upload("owner-x", "PASSPORT", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        UUID documentId = documents.findByPartnerIdOrderByUploadedAtDesc(ownerId).get(0).getId();
        UUID strangerId = createPartner("owner-y");

        mvc.perform(get("/api/v1/admin/partners/" + strangerId + "/kyc/documents/" + documentId).with(staff("ADMIN")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("L'ouverture d'une piece n'est pas mise en cache et laisse une trace sans donnee personnelle")
    void openingADocumentIsPrivateAndAudited() throws Exception {
        UUID partnerId = createPartner("owner-open");
        upload("owner-open", "NATIONAL_ID_CARD", "FRONT", jpeg(1024)).andExpect(status().isCreated());
        UUID documentId = documents.findByPartnerIdOrderByUploadedAtDesc(partnerId).get(0).getId();

        mvc.perform(get("/api/v1/admin/partners/" + partnerId + "/kyc/documents/" + documentId).with(staff("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")));

        List<String> lines = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(lines).anyMatch(line -> line.contains("event=PARTNER_KYC_DOCUMENT_VIEWED")
                && line.contains(partnerId.toString()) && line.contains(documentId.toString()));
    }

    @Test
    @DisplayName("Aucun nom de fichier d'origine n'est conserve ni journalise")
    void originalFilenameIsNeverKept() throws Exception {
        UUID partnerId = createPartner("owner-name");
        MockMultipartFile file = new MockMultipartFile("file", "carte-identite-jean-dupont.jpg",
                MediaType.IMAGE_JPEG_VALUE, jpeg(1024));
        mvc.perform(identityUpload(file).param("type", "OWNER_IDENTITY").param("identityKind", "PASSPORT")
                .param("side", "FRONT").with(owner("owner-name"))).andExpect(status().isCreated());

        assertThat(documents.findByPartnerIdOrderByUploadedAtDesc(partnerId).get(0).getOriginalFilename())
                .doesNotContain("jean").doesNotContain("dupont").startsWith("piece-");
        assertThat(logs.list.stream().map(ILoggingEvent::getFormattedMessage))
                .noneMatch(line -> line.contains("jean") || line.contains("dupont"));
    }

    @Test
    @DisplayName("La liste des pieces du partenaire ne porte ni contenu ni URL")
    void ownDocumentsListCarriesNoContent() throws Exception {
        createPartner("owner-list");
        upload("owner-list", "NATIONAL_ID_CARD", "FRONT", jpeg(1024)).andExpect(status().isCreated());

        String body = mvc.perform(get("/api/v1/partners/me/documents").with(owner("owner-list")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].identityKind").value("NATIONAL_ID_CARD"))
                .andExpect(jsonPath("$[0].side").value("FRONT"))
                .andExpect(jsonPath("$[0].status").value("UPLOADED"))
                .andReturn().getResponse().getContentAsString();
        JsonNode first = mapper.readTree(body).get(0);
        assertThat(first.has("storageKey")).isFalse();
        assertThat(first.has("downloadPath")).isFalse();
        assertThat(first.has("filename")).isFalse();
    }

    @Test
    @DisplayName("Les exigences annoncent la piece unique et ses deux types acceptes")
    void requirementsAnnounceAcceptedKinds() throws Exception {
        createPartner("owner-req");
        mvc.perform(get("/api/v1/partners/onboarding/requirements")
                        .param("countryCode", "CM").param("partnerType", "COMPANY").with(owner("owner-req")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rules[0].documentType").value("OWNER_IDENTITY"))
                .andExpect(jsonPath("$.rules[0].acceptedKinds[0].kind").value("NATIONAL_ID_CARD"))
                .andExpect(jsonPath("$.rules[0].acceptedKinds[0].sides[1]").value("BACK"))
                .andExpect(jsonPath("$.rules[0].acceptedKinds[1].kind").value("PASSPORT"))
                .andExpect(jsonPath("$.rules[0].acceptedKinds[1].sides.length()").value(1));
    }

    // ------------------------------------------------------------------ outils

    private UUID createPartner(String owner) throws Exception {
        String body = """
                {"legalName":"Structure %s","businessType":"COMPANY","contactEmail":"%s@yeyamo.test",
                 "primaryCountryCode":"CM","operatingCountries":["CM"]}""".formatted(owner, owner);
        String response = mvc.perform(post("/api/v1/partners").contentType(MediaType.APPLICATION_JSON)
                        .content(body).with(owner(owner)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(mapper.readTree(response).get("id").asText());
        assertThat(partners.findById(id).orElseThrow().getStatus()).isEqualTo(PartnerStatus.DRAFT);
        return id;
    }

    private ResultActions upload(String owner, String kind, String side, byte[] content) throws Exception {
        return mvc.perform(identityUpload(content).param("type", "OWNER_IDENTITY").param("identityKind", kind)
                .param("side", side).with(owner(owner)));
    }

    private MockMultipartHttpServletRequestBuilder identityUpload(byte[] content) {
        boolean png = content.length > 3 && (content[0] & 0xff) == 0x89;
        return identityUpload(new MockMultipartFile("file", "photo",
                png ? MediaType.IMAGE_PNG_VALUE : MediaType.IMAGE_JPEG_VALUE, content));
    }

    private MockMultipartHttpServletRequestBuilder identityUpload(MockMultipartFile file) {
        return multipart("/api/v1/partners/me/documents").file(file);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor owner(String subject) {
        return jwt().jwt(builder -> builder.subject(subject))
                .authorities(new SimpleGrantedAuthority("ROLE_PARTNER"));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor staff(String role) {
        return jwt().jwt(builder -> builder.subject("staff-" + role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    /**
     * Une VRAIE image, completee jusqu'a la taille demandee (AP 1.1).
     *
     * <p><strong>Pourquoi ce changement.</strong> Ces fabriques ne posaient que les
     * octets MAGIQUES suivis de zeros -- ce que {@code DocumentUploadPolicy}
     * accepte, puisqu'il ne verifie que les trois ou quatre premiers octets. Depuis
     * que les metadonnees sont retirees avant stockage, le decoupage rencontre ces
     * zeros et ne trouve aucune structure : l'envoi echouait. Le scenario etait
     * faux, pas la regle -- une piece d'identite est une photo, pas quatre octets
     * suivis de vide.</p>
     *
     * <p>Le remplissage est ajoute APRES la fin de l'image : les decodeurs
     * s'arretent au marqueur de fin, donc la taille exacte demandee est conservee
     * et les scenarios de bornes restent justes au d'octet pres.</p>
     */
    private static byte[] jpeg(int size) {
        return padded(encoded("jpeg"), size);
    }

    private static byte[] png(int size) {
        return padded(encoded("png"), size);
    }

    private static byte[] encoded(String format) {
        try {
            java.awt.image.BufferedImage image =
                    new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            if (!javax.imageio.ImageIO.write(image, format, out)) {
                throw new IllegalStateException("Aucun encodeur " + format);
            }
            return out.toByteArray();
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static byte[] padded(byte[] image, int size) {
        if (size <= image.length) {
            return image;
        }
        byte[] bytes = new byte[size];
        System.arraycopy(image, 0, bytes, 0, image.length);
        return bytes;
    }
}
