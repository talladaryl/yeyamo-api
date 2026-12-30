package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * G0.1 — une entite dont l'identifiant est GENERE ne doit jamais recevoir son
 * identifiant du code.
 *
 * <p><strong>Le defaut, et sa mecanique exacte.</strong>
 * {@code TicketOutboxEntity} declarait
 * {@code @GeneratedValue(strategy = GenerationType.UUID)}, et
 * {@code OutboxService.publishEvent} posait l'identifiant lui-meme. Spring Data
 * decide « neuve ou pas » dans
 * {@code JpaMetamodelEntityInformation.isNew} : sans attribut de version, la
 * reponse est {@code id == null}. L'identifiant etant pose, l'entite passait pour
 * ancienne, et {@code SimpleJpaRepository.save} appelait {@code merge} au lieu de
 * {@code persist}. Hibernate ne trouvait pas la ligne, interrogeait
 * {@code EntityPersister.isTransient}, obtenait {@code FALSE} -- un identifiant
 * genere ne peut pas avoir ete pose a la main -- et levait
 * {@code StaleObjectStateException}. Les trois routes de la recette du 30/12
 * ({@code POST /tickets/orders}, {@code .../staff/by-email},
 * {@code .../staff/by-handle}) rendaient 500 sur cette seule ligne.</p>
 *
 * <p><strong>Pourquoi ce test est a la racine et pas dans ticket-service.</strong>
 * La regle n'a de valeur que repo-large : le depot compte 296 entites, dont 52 a
 * identifiant genere. Ce module est le seul dont les tests remontent au dossier
 * parent -- c'est deja le cas de {@code NoLocalJwtSecretFallbackTest} et de
 * {@code InternalRoutesAreDeclaredInSecurityConfigTest}. Aucun code du starter
 * n'est touche : ce fichier est un test, rien de plus.</p>
 *
 * <p><strong>Ce que la regle ne dit pas.</strong> Elle n'interdit pas de poser un
 * identifiant : 242 des 296 entites le font, et c'est la convention du depot
 * ({@code @Id} seul, generateur « assigne »). Elle interdit la CONTRADICTION
 * entre les deux. Les tests, eux, sont hors champ : ils posent des identifiants
 * sur des entites simulees qui ne passent jamais par un vrai depot.</p>
 */
class AssignedIdVersionedEntitiesAreNewTest {

    /** La racine du depot : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    /** Le bloc qui suit {@code @Id}, jusqu'au point-virgule du champ. */
    private static final Pattern ID_BLOCK = Pattern.compile("@Id\\b(.{0,400}?);", Pattern.DOTALL);

    private static final Pattern IS_ENTITY = Pattern.compile("^\\s*@Entity\\b|\\A@Entity\\b|[;}]@Entity\\b",
            Pattern.MULTILINE);

    /**
     * Les commentaires sont retires AVANT toute recherche. Les corrections de
     * G0.1 s'expliquent dans le code, et une explication qui cite
     * {@code @GeneratedValue} ou {@code setId} ne doit pas faire echouer la
     * verification qu'elle documente.
     */
    private static String withoutComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private static String read(Path path) {
        try {
            return withoutComments(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    /** Tous les fichiers Java du depot sous le dossier demande, hors {@code target}. */
    private static List<Path> javaSources(String leaf) throws IOException {
        String needle = Path.of("src", leaf, "java").toString();
        try (Stream<Path> walk = Files.walk(REPOSITORY)) {
            return walk.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> path.toString().contains(needle))
                    .filter(path -> !path.toString().contains("target"))
                    .sorted()
                    .toList();
        }
    }

    /** Nom simple -> chemin, pour chaque entite dont l'identifiant est GENERE. */
    private static Map<String, Path> entitiesWithGeneratedId() throws IOException {
        Map<String, Path> found = new LinkedHashMap<>();
        for (Path path : javaSources("main")) {
            String source = read(path);
            if (!IS_ENTITY.matcher(source).find()) {
                continue;
            }
            Matcher block = ID_BLOCK.matcher(source);
            if (block.find() && block.group(1).contains("@GeneratedValue")) {
                String name = path.getFileName().toString();
                found.put(name.substring(0, name.length() - ".java".length()), path);
            }
        }
        return found;
    }

    @Test
    @DisplayName("Aucun code de production ne pose l'identifiant d'une entite a identifiant genere")
    void generatedIdIsNeverAssignedInProductionCode() throws IOException {
        Map<String, Path> generated = entitiesWithGeneratedId();
        assertTrue(generated.size() >= 40,
                "le recensement doit couvrir les entites a identifiant genere, trouvees : " + generated.size());

        List<String> offenders = new ArrayList<>();
        for (Path path : javaSources("main")) {
            String source = read(path);
            for (String entity : generated.keySet()) {
                if (!source.contains(entity)) {
                    continue;
                }
                // `X machin = new X(); ... machin.setId(` — la forme exacte du defaut.
                Matcher creation = Pattern.compile("(\\w+)\\s*=\\s*new\\s+" + Pattern.quote(entity) + "\\s*\\(\\s*\\)")
                        .matcher(source);
                while (creation.find()) {
                    String variable = creation.group(1);
                    String tail = source.substring(creation.end(),
                            Math.min(source.length(), creation.end() + 1500));
                    if (Pattern.compile(Pattern.quote(variable) + "\\.setId\\s*\\(").matcher(tail).find()) {
                        offenders.add(relative(path) + " : " + variable + ".setId sur " + entity);
                    }
                }
                // Le meme defaut ecrit avec un constructeur Lombok.
                if (Pattern.compile(Pattern.quote(entity) + "\\.builder\\s*\\(\\s*\\)[\\s\\S]{0,800}?\\.id\\s*\\(")
                        .matcher(source).find()) {
                    offenders.add(relative(path) + " : " + entity + ".builder().id(...)");
                }
            }
        }
        assertTrue(offenders.isEmpty(),
                "identifiant genere pose dans le code :\n  " + String.join("\n  ", offenders));
    }

    @Test
    @DisplayName("L'outbox de ticket-service est neuve a la construction, et le dit a Spring Data")
    void ticketOutboxDeclaresItselfNew() {
        Path entity = REPOSITORY.resolve("ticket-service/src/main/java/com/yeyamo_mobile/api/"
                + "ticket_service/infrastructure/outbox/TicketOutboxEntity.java");
        assertTrue(Files.exists(entity), "l'entite d'outbox de ticket-service existe");
        String source = read(entity);

        Matcher block = ID_BLOCK.matcher(source);
        assertTrue(block.find(), "l'entite declare un @Id");
        assertAll(
                () -> assertFalse(block.group(1).contains("@GeneratedValue"),
                        "l'identifiant est ASSIGNE : c'est le code qui le pose"),
                () -> assertTrue(source.contains("implements Persistable<UUID>"),
                        "Spring Data doit savoir que l'entite est neuve sans deviner"),
                () -> assertTrue(Pattern.compile("@Transient\\s+private boolean fresh = true;").matcher(source).find(),
                        "le drapeau de nouveaute est vrai a la construction, et hors base"),
                () -> assertTrue(source.contains("@PostPersist") && source.contains("@PostLoad"),
                        "une ligne ecrite ou relue n'est plus neuve, sans quoi le publieur la reinsererait"),
                () -> assertTrue(Pattern.compile("public boolean isNew\\(\\)\\s*\\{\\s*return fresh;").matcher(source)
                        .find(), "isNew() rend le drapeau, pas une devinette sur l'identifiant"));
    }

    @Test
    @DisplayName("Toutes les autres outbox du depot gardent la convention de l'identifiant assigne")
    void everyOtherOutboxKeepsAnAssignedId() throws IOException {
        List<String> generatedOutboxes = new ArrayList<>();
        int assigned = 0;
        for (Path path : javaSources("main")) {
            String name = path.getFileName().toString();
            if (!name.toLowerCase().contains("outbox") || !name.endsWith(".java")) {
                continue;
            }
            String source = read(path);
            if (!IS_ENTITY.matcher(source).find()) {
                continue;
            }
            Matcher block = ID_BLOCK.matcher(source);
            if (!block.find()) {
                continue;
            }
            if (block.group(1).contains("@GeneratedValue")) {
                /*
                 * Un identifiant GENERE n'est fautif que si le code le pose
                 * aussi -- c'est la regle du premier test. La seule outbox dans
                 * ce cas est l'ancienne de ticket-service, derriere le profil
                 * « legacy-ticket-api » : son constructeur Lombok ne pose PAS
                 * `.id(...)`, Hibernate le fabrique, et l'entite est donc neuve
                 * aux yeux de Spring Data. Elle est nommee ici pour que son
                 * retrait, ou un `.id(...)` ajoute un jour, se voie.
                 */
                generatedOutboxes.add(relative(path));
            } else {
                assigned++;
            }
        }
        final int assignedCount = assigned;
        assertAll(
                () -> assertTrue(assignedCount >= 15,
                        "le depot compte une outbox par service, vu : " + assignedCount),
                () -> assertEquals(
                        List.of("ticket-service/src/main/java/com/yeyamo_mobile/api/ticket_service/"
                                + "domain/model/OutboxEvent.java"),
                        generatedOutboxes,
                        "la seule outbox a identifiant genere est l'ancienne, sous profil, qui ne le pose jamais"));
    }

    @Test
    @DisplayName("Le lieu porte un identifiant assigne, et les deux chemins de creation le posent")
    void placeDeclaresAnAssignedIdAndBothPathsSetIt() {
        Path entity = REPOSITORY.resolve("place-service/src/main/java/com/yeyamo_mobile/api/"
                + "place_service/models/Place.java");
        Path intake = REPOSITORY.resolve("place-service/src/main/java/com/yeyamo_mobile/api/"
                + "place_service/proposal/PlaceProposalIntake.java");
        Path service = REPOSITORY.resolve("place-service/src/main/java/com/yeyamo_mobile/api/"
                + "place_service/service/PlaceService.java");
        assertTrue(Files.exists(entity) && Files.exists(intake) && Files.exists(service),
                "l'entite et ses deux chemins de creation existent");

        String place = read(entity);
        Matcher block = ID_BLOCK.matcher(place);
        assertTrue(block.find(), "Place declare un @Id");
        assertAll(
                () -> assertFalse(block.group(1).contains("@GeneratedValue"),
                        "places.id n'a pas de DEFAULT en base : l'identifiant vient du code"),
                () -> assertTrue(place.contains("implements Persistable<UUID>"),
                        "sans cela, save() repasse par merge et leve StaleObjectStateException"),
                () -> assertTrue(Pattern.compile("@Transient\\s+private boolean fresh = true;").matcher(place).find(),
                        "neuf a la construction"),
                () -> assertTrue(place.contains("@PostPersist") && place.contains("@PostLoad"),
                        "une mise a jour part d'une entite relue : elle doit rester un merge"),
                /*
                 * Les deux chemins DOIVENT poser l'identifiant : la colonne n'a
                 * pas de valeur par defaut, et le suffixe de slug deterministe de
                 * F0.2 en derive dans PlaceService.
                 */
                () -> assertTrue(read(intake).contains("place.setId(UUID.randomUUID())"),
                        "l'admission des propositions pose l'identifiant"),
                () -> assertTrue(read(service).contains("place.setId(placeId)"),
                        "la creation par la route REST pose l'identifiant"));
    }

    @Test
    @DisplayName("Aucun @Version d'un type OBJET n'est initialise : il doit etre nul a la construction")
    void noObjectVersionIsPreInitialised() throws IOException {
        List<String> offenders = new ArrayList<>();
        int primitives = 0;
        int objects = 0;
        for (Path path : javaSources("main")) {
            String source = read(path);
            if (!IS_ENTITY.matcher(source).find()) {
                continue;
            }
            Matcher version = Pattern.compile("@Version\\b(.{0,200}?);", Pattern.DOTALL).matcher(source);
            if (!version.find()) {
                continue;
            }
            String declaration = version.group(1).replaceAll("\\s+", " ").trim();
            /*
             * Un @Version PRIMITIF est sans danger, et c'est le cas de 56 des 60
             * entites versionnees du depot : Spring Data retombe explicitement sur
             * le controle par identifiant quand le type de la version est primitif
             * (`JpaMetamodelEntityInformation.isNew`). Seul un type OBJET fait
             * decider la version -- et un objet deja initialise n'est jamais nul,
             * donc l'entite n'est JAMAIS neuve.
             */
            if (Pattern.compile("\\b(long|int)\\s+\\w+").matcher(declaration).find()) {
                primitives++;
                continue;
            }
            objects++;
            // L'initialiseur du CHAMP, pas celui d'une annotation : `@Column(name = "x")`
            // porte un `=` qui n'a rien a voir.
            if (Pattern.compile("(Long|Integer)\\s+\\w+\\s*=").matcher(declaration).find()) {
                offenders.add(relative(path) + " : " + declaration);
            }
        }
        assertTrue(primitives + objects >= 50,
                "le recensement doit voir les entites versionnees, vu : " + (primitives + objects));
        assertTrue(objects >= 4, "il reste des versions de type objet a surveiller, vu : " + objects);
        assertTrue(offenders.isEmpty(),
                "version de type objet initialisee, donc isNew() toujours fausse :\n  "
                        + String.join("\n  ", offenders));
    }

    @Test
    @DisplayName("La convention du depot reste l'identifiant assigne, pas le generateur")
    void theRepositoryConventionIsAnAssignedId() throws IOException {
        int entities = 0;
        int withGenerator = 0;
        for (Path path : javaSources("main")) {
            String source = read(path);
            if (!IS_ENTITY.matcher(source).find()) {
                continue;
            }
            entities++;
            Matcher block = ID_BLOCK.matcher(source);
            if (block.find() && block.group(1).contains("@GeneratedValue")) {
                withGenerator++;
            }
        }
        assertTrue(entities >= 250, "le recensement doit voir toutes les entites, vu : " + entities);
        assertEquals(true, withGenerator < entities / 2,
                "la convention majoritaire est l'identifiant assigne : " + withGenerator + " generes sur " + entities);
    }

    private static String relative(Path path) {
        return REPOSITORY.relativize(path).toString().replace('\\', '/');
    }
}
