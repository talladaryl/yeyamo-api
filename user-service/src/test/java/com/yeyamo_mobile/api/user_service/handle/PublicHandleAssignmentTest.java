package com.yeyamo_mobile.api.user_service.handle;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * T2-D 1.2 - L'attribution de l'identifiant public : collisions, alias, choix.
 *
 * <p><strong>Ce qui n'existait pas.</strong> Aucun identifiant public cote
 * serveur. Le « @... » etait calcule sur le telephone, avec le repli
 * « Explorateur » -- donc ni unique, ni stable, ni utilisable comme lien.</p>
 *
 * <p>Les regles verifiees ici sont celles qui demandent la base : un identifiant
 * CHOISI n'est jamais reecrit, l'ancien identifiant survit en alias, et un alias
 * n'est jamais reattribue. La derivation du nom, elle, est testee sans base par
 * {@code PublicHandleTest}.</p>
 */
class PublicHandleAssignmentTest {

    /** Un identifiant choisi n'est jamais remplace par l'approbation. */
    @Test
    void aChosenHandleIsNeverRewritten() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleService.java"));
        String rename = method(service, "public String renameGenerated(UserProfileEntity profile, String preferredName) {");
        assertTrue(rename.contains("if (\"CHOSEN\".equals(profile.getHandleSource()))"),
                "le premier test de la methode doit etre la provenance");
        assertTrue(rename.indexOf("CHOSEN") < rename.indexOf("PublicHandle.from"),
                "on refuse AVANT de deriver quoi que ce soit");
    }

    /** L'ancien identifiant survit en alias, donc les liens aboutissent. */
    @Test
    void theOldHandleSurvivesAsAnAlias() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleService.java"));
        String rename = method(service, "public String renameGenerated(UserProfileEntity profile, String preferredName) {");
        assertTrue(rename.contains("aliases.save(new HandleAliasEntity(previous"));
        assertTrue(rename.indexOf("aliases.save") < rename.indexOf("profile.setPublicHandle(handle)"));
    }

    /** Un alias n'est jamais repris par un autre compte. */
    @Test
    void anAliasIsNeverReassigned() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleService.java"));
        String free = method(service, "private boolean isFree(String handle, String authUserId) {");
        assertTrue(free.contains("aliases.findById(handle)"), "les alias comptent comme pris");
        assertTrue(free.contains("return !takenByAnother && !isAlias;"));
        assertTrue(free.contains("!other.getAuthUserId().equals(authUserId)"));
        assertTrue(free.contains("!alias.getAuthUserId().equals(authUserId)"));
    }

    /** La collision ajoute un suffixe, et n'ecrase jamais. */
    @Test
    void collisionsAreSuffixedNeverOverwritten() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleService.java"));
        String available = method(service, "private String available(String candidate, String authUserId) {");
        assertTrue(available.contains("PublicHandle.withSuffix(base, attempt)"));
        assertTrue(available.contains("MAX_ATTEMPTS"));
        assertTrue(available.contains("neutralHandle(authUserId)"));
        assertFalse(service.toLowerCase(java.util.Locale.ROOT).contains("\"explorateur\""),
                "ce service ne doit jamais produire « explorateur »");
    }

    /** Un alias mene au profil : c'est la redirection demandee. */
    @Test
    void anAliasResolvesToTheProfile() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleService.java"));
        String resolve = method(service, "public Optional<UserProfileEntity> resolve(String handle) {");
        assertTrue(resolve.indexOf("findByPublicHandle") < resolve.indexOf("aliases.findById"),
                "l'identifiant courant d'abord, les alias ensuite");

        String controller = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/UserProfileController.java"));
        assertTrue(controller.contains("@GetMapping(\"/handle/{handle}\")"));
        assertTrue(controller.contains("handles.resolve(handle)"));
        assertTrue(controller.contains("HttpStatus.NOT_FOUND"),
                "un identifiant inconnu rend 404, pas une liste vide");
    }

    /** L'approbation renomme depuis le nom COMMERCIAL, repli sur le nom legal. */
    @Test
    void approvalRenamesFromTheTradeName() {
        String consumer = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/partner/PartnerStatusConsumer.java"));
        String rename = method(consumer, "private void renameHandleOnApproval(String owner, String status, JsonNode payload) {");
        assertTrue(rename.contains("!\"APPROVED\".equals(status)"), "seulement a l'approbation");
        assertTrue(rename.contains("text(payload, \"tradeName\")"));
        assertTrue(rename.contains("tradeName != null && !tradeName.isBlank() ? tradeName : legalName"),
                "nom commercial d'abord, nom legal en repli");
        assertTrue(rename.contains("catch (RuntimeException failure)"));

        String partner = read(Path.of("..").resolve(
                "partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/application/PartnerService.java"));
        assertTrue(partner.contains("payload.put(\"tradeName\", partner.getTradeName());"));
    }

    /** Le rattrapage est rejouable, silencieux, et ne touche aucun identifiant existant. */
    @Test
    void theBackfillIsReplayableAndSilent() {
        String backfill = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/user_service/handle/PublicHandleBackfill.java"));
        assertTrue(backfill.contains("user.public-handle.v1"));
        assertTrue(backfill.contains("if (marks.existsById(RUN_ID))"), "rejouable sans difference");
        assertTrue(backfill.contains("findWithoutPublicHandle()"),
                "il ne lit que les comptes sans identifiant");
        assertFalse(backfill.contains("outbox"), "un rattrapage ne doit jamais sonner");

        String partnerBackfill = read(Path.of("..").resolve(
                "partner-service/src/main/java/com/yeyamo_mobile/api/partner_service/infrastructure/messaging/PartnerStatusBackfill.java"));
        assertTrue(partnerBackfill.contains("payload.put(\"replay\", true);"));
        assertTrue(partnerBackfill.contains("partner.status_changed.v3"),
                "un nouveau RUN_ID, sinon le rejeu ne part jamais");
        assertTrue(partnerBackfill.contains("payload.put(\"tradeName\", partner.getTradeName());"));
    }

    /** L'identifiant voyage jusqu'aux trois reponses que l'application lit. */
    @Test
    void theHandleReachesEveryResponse() {
        for (String dto : java.util.List.of("PublicProfileResponse", "MyProfileResponse", "UserProfileSummaryResponse")) {
            String source = read(Path.of(
                    "src/main/java/com/yeyamo_mobile/api/user_service/interfaces/rest/dto/" + dto + ".java"));
            assertTrue(source.contains("String username"), dto + " doit porter l'identifiant");
            assertTrue(source.contains("getPublicHandle()"), dto + " doit le lire du profil");
        }
    }

    private String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, "methode introuvable : " + signature);
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new IllegalStateException("corps non termine");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
