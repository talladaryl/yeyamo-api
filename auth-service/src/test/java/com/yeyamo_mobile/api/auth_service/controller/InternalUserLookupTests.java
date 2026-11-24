package com.yeyamo_mobile.api.auth_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * La recherche d'un compte par adresse e-mail : elle rend un identifiant et rien
 * d'autre, et l'adresse n'apparaît dans aucune trace.
 */
class InternalUserLookupTests {

    private static final String EMAIL = "scanneur@exemple.test";

    private final UserRepository users = mock(UserRepository.class);
    private final InternalUserLookupController controller = new InternalUserLookupController(users);

    private ListAppender<ILoggingEvent> logs;
    private Logger root;

    @BeforeEach
    void captureLogs() {
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        logs = new ListAppender<>();
        logs.start();
        root.setLevel(Level.INFO);
        root.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        root.detachAppender(logs);
    }

    @Test
    @DisplayName("Un compte actif rend son identifiant, et rien d'autre")
    void activeAccountReturnsOnlyItsIdentifier() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user(42L, UserStatus.ACTIVE)));

        var response = controller.lookupByEmail(new InternalUserLookupController.LookupRequest(EMAIL));

        assertThat(response.authUserId()).isEqualTo("42");
        // Le record n'a qu'un seul composant : rien d'autre ne peut sortir.
        assertThat(InternalUserLookupController.LookupResponse.class.getRecordComponents()).hasSize(1);
    }

    @Test
    @DisplayName("L'adresse est normalisée avant la recherche")
    void emailIsNormalisedBeforeLookup() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user(42L, UserStatus.ACTIVE)));

        var response = controller.lookupByEmail(
                new InternalUserLookupController.LookupRequest("  Scanneur@Exemple.TEST  "));

        assertThat(response.authUserId()).isEqualTo("42");
    }

    @Test
    @DisplayName("Un compte inconnu rend 404")
    void unknownAccountIsNotFound() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.lookupByEmail(new InternalUserLookupController.LookupRequest(EMAIL)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(thrown -> assertThat(((ResponseStatusException) thrown).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Un compte inactif rend le même 404 qu'un compte inconnu")
    void inactiveAccountIsIndistinguishableFromAnUnknownOne() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user(42L, UserStatus.INACTIVE)));

        assertThatThrownBy(() -> controller.lookupByEmail(new InternalUserLookupController.LookupRequest(EMAIL)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("STAFF_ACCOUNT_NOT_FOUND");
    }

    @Test
    @DisplayName("L'adresse recherchée n'apparaît dans aucune trace")
    void theEmailIsNeverLogged() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user(42L, UserStatus.ACTIVE)));
        controller.lookupByEmail(new InternalUserLookupController.LookupRequest(EMAIL));
        when(users.findByEmail("absent@exemple.test")).thenReturn(Optional.empty());
        try {
            controller.lookupByEmail(new InternalUserLookupController.LookupRequest("absent@exemple.test"));
        } catch (ResponseStatusException ignored) {
            // Le refus est attendu : c'est la trace qui est examinée.
        }

        List<String> lines = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(lines).isNotEmpty();
        assertThat(lines).noneMatch(line -> line.contains("scanneur") || line.contains("exemple.test")
                || line.contains("@"));
        // La trace dit seulement si la recherche a abouti.
        assertThat(lines).anyMatch(line -> line.contains("event=INTERNAL_USER_LOOKUP found=true"));
        assertThat(lines).anyMatch(line -> line.contains("event=INTERNAL_USER_LOOKUP found=false"));
    }

    private static User user(long id, UserStatus status) {
        User user = new User();
        user.setId(id);
        user.setEmail(EMAIL);
        user.setStatus(status);
        return user;
    }
}
