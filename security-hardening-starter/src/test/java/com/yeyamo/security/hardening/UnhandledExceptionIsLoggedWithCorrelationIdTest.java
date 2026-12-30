package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * G0.6 a — une exception non prevue est toujours ecrite, avec son
 * {@code correlationId}.
 *
 * <p><strong>Le recensement qui a motive cette regle.</strong> Le depot compte 36
 * gestionnaires globaux. Onze seulement declaraient un
 * {@code @ExceptionHandler(Exception.class)}, et parmi eux
 * <strong>trois</strong> — admin, event et place — attrapaient l'exception,
 * rendaient 500, et n'ecrivaient RIEN. C'est la reponse exacte au « aucune
 * exception journalisee, seulement status=500 » de R18 : l'exception etait bien
 * la, le gestionnaire l'a bien vue, et personne ne l'a notee.</p>
 *
 * <p><strong>Les vingt-cinq autres</strong> ne declarent aucun gestionnaire
 * general : leur exception remonte jusqu'au filtre du starter, qui l'ecrit
 * desormais en ERREUR. Les deux moities sont donc couvertes — celle qui attrape
 * par cette regle de source, celle qui laisse passer par le filtre.</p>
 */
class UnhandledExceptionIsLoggedWithCorrelationIdTest {

    /** La racine du depot : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    private ListAppender<ILoggingEvent> appender;
    private Logger filterLogger;

    @BeforeEach
    void captureTheLog() {
        filterLogger = (Logger) LoggerFactory.getLogger(SecurityHardeningFilter.class);
        appender = new ListAppender<>();
        appender.start();
        filterLogger.addAppender(appender);
        filterLogger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void releaseTheLog() {
        filterLogger.detachAppender(appender);
        appender.stop();
    }

    private static HardeningProperties properties() {
        HardeningProperties properties = new HardeningProperties();
        properties.setAllowedOrigins(List.of("https://app.yeyamo.example"));
        return properties;
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    /** Les commentaires sont retires : une explication ne vaut pas une trace. */
    private static String withoutComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    /** Tous les {@code @ControllerAdvice} de production du depot. */
    private static List<Path> globalHandlers() throws IOException {
        try (Stream<Path> walk = Files.walk(REPOSITORY)) {
            return walk.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> path.toString().contains(Path.of("src", "main", "java").toString()))
                    .filter(path -> !path.toString().contains("target"))
                    .filter(path -> {
                        String body = read(path);
                        return body.contains("@RestControllerAdvice") || body.contains("@ControllerAdvice");
                    })
                    .sorted()
                    .toList();
        }
    }

    @Test
    @DisplayName("Le filtre ecrit la panne en ERREUR, avec le correlationId de la requete")
    void theFilterLogsTheFailureWithTheCorrelationId() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tickets/orders");
        request.setRequestURI("/api/v1/tickets/orders");
        request.addHeader("X-Correlation-Id", "mobile-1798625052004-eq4o1k73");

        assertThrows(IllegalStateException.class, () -> new SecurityHardeningFilter(properties())
                .doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
                    throw new IllegalStateException("rien");
                }));

        List<ILoggingEvent> errors = appender.list.stream()
                .filter(event -> event.getLevel() == Level.ERROR)
                .toList();
        assertEquals(1, errors.size());
        String message = errors.get(0).getFormattedMessage();
        assertAll(
                // Le correlationId est CE QUI PERMET de retrouver la requete du mobile.
                () -> assertTrue(message.contains("mobile-1798625052004-eq4o1k73"), message),
                () -> assertTrue(message.contains("java.lang.IllegalStateException"), message),
                () -> assertTrue(errors.get(0).getThrowableProxy() != null, "la pile est jointe"));
    }

    @Test
    @DisplayName("Tout gestionnaire qui attrape Exception l'ecrit en ERREUR")
    void everyGenericHandlerLogsAtErrorLevel() throws IOException {
        List<String> offenders = new ArrayList<>();
        int generic = 0;
        for (Path path : globalHandlers()) {
            String body = withoutComments(read(path));
            Matcher catchesEverything = Pattern
                    .compile("@ExceptionHandler\\(\\s*(Exception|Throwable)\\.class\\s*\\)")
                    .matcher(body);
            if (!catchesEverything.find()) {
                continue;
            }
            generic++;
            if (!Pattern.compile("(log|LOGGER|logger)\\.error").matcher(body).find()) {
                offenders.add(REPOSITORY.relativize(path).toString().replace('\\', '/'));
            }
        }
        assertTrue(generic >= 10, "le recensement doit voir les gestionnaires generaux, vu : " + generic);
        assertEquals(List.of(), offenders,
                "un gestionnaire general qui n'ecrit rien :\n  " + String.join("\n  ", offenders));
    }

    @Test
    @DisplayName("Les trois services de la recette ecrivent bien le type et le correlationId")
    void thethreeServicesOfTheRecipeNameTheTypeAndTheCorrelationId() {
        List<String> handlers = List.of(
                "admin-service/src/main/java/com/yeyamo_mobile/api/admin_service/exception/GlobalExceptionHandler.java",
                "event-service/src/main/java/com/yeyamo_mobile/api/event_service/exception/GlobalExceptionHandler.java",
                "place-service/src/main/java/com/yeyamo_mobile/api/place_service/exception/GlobalExceptionHandler.java");
        for (String relative : handlers) {
            Path path = REPOSITORY.resolve(relative);
            assertTrue(Files.exists(path), relative + " n'existe plus");
            String body = withoutComments(read(path));
            assertAll(
                    () -> assertTrue(body.contains("event=UNHANDLED_EXCEPTION"), relative),
                    () -> assertTrue(body.contains("getClass().getName()"), relative + " : le TYPE est nomme"),
                    () -> assertTrue(body.contains("correlationId="), relative + " : le correlationId est la"));
        }
    }

    @Test
    @DisplayName("Aucun gestionnaire ne recopie le corps de la requete dans le journal")
    void nohandlerLogsTheRequestBody() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path path : globalHandlers()) {
            String body = withoutComments(read(path));
            /*
             * Les formes par lesquelles un corps ou un en-tete entrerait dans une
             * trace. Lire un en-tete pour en tirer le correlationId est permis ;
             * le POSER dans une ligne de journal ne l'est pas.
             */
            Matcher logging = Pattern.compile("(log|LOGGER|logger)\\.(error|warn|info)\\(([^;]{0,400});",
                    Pattern.DOTALL).matcher(body);
            while (logging.find()) {
                String call = logging.group(3);
                if (call.contains("getBody()") || call.contains("getParameterMap")
                        || call.contains("getHeader(\"Authorization\")") || call.contains("getQueryString")) {
                    offenders.add(REPOSITORY.relativize(path).toString().replace('\\', '/'));
                }
            }
        }
        assertEquals(List.of(), offenders,
                "donnee de requete recopiee dans un journal :\n  " + String.join("\n  ", offenders));
    }
}
