package com.yeyamo_mobile.api.auth_service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.Role;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.AdminUserProfileProjectionRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * T2-A 1.4. Le rattrapage d'identite, et surtout ce qu'il n'envoie PAS.
 *
 * <p>En production, un seul compte n'a pas de profil social : auth 1. Ces tests
 * fixent qui doit en recevoir un et qui ne doit pas -- un compte de console n'a
 * rien a faire dans la recherche de comptes ni dans les suggestions.</p>
 */
class UserIdentityBackfillTests {
    private UserRepository users;
    private AdminUserProfileProjectionRepository projections;
    private UserIdentityBackfillRepository marks;
    private AuthEventOutbox outbox;
    private UserIdentityBackfill backfill;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        projections = mock(AdminUserProfileProjectionRepository.class);
        marks = mock(UserIdentityBackfillRepository.class);
        outbox = mock(AuthEventOutbox.class);
        when(projections.findAll()).thenReturn(List.of());
        backfill = new UserIdentityBackfill(users, projections, marks, outbox);
    }

    private static User account(long id, UserStatus status, Instant lastLoginAt, Roles... roles) {
        User user = new User();
        user.setId(id);
        user.setStatus(status);
        user.setLastLoginAt(lastLoginAt);
        user.setRoles(new java.util.HashSet<>(Set.of()));
        for (Roles code : roles) {
            Role role = new Role();
            role.setCode(code);
            user.getRoles().add(role);
        }
        return user;
    }

    @Test
    @DisplayName("un compte mobile ordinaire reçoit son identité rejouée")
    void anOrdinaryMobileAccountIsRepublished() {
        when(marks.existsById(anyString())).thenReturn(false);
        User mobile = account(4, UserStatus.ACTIVE, Instant.now(), Roles.USER);
        when(users.findAll()).thenReturn(List.of(mobile));

        assertEquals(1, backfill.publishOnce());

        verify(outbox).identityBackfilled(eq(mobile), any(), anyString());
    }

    @Test
    @DisplayName("un compte de console n'obtient jamais de profil social")
    void aConsoleAccountIsNeverGivenAProfile() {
        when(marks.existsById(anyString())).thenReturn(false);
        when(users.findAll()).thenReturn(List.of(
                account(1, UserStatus.ACTIVE, Instant.now(), Roles.USER, Roles.SUPER_ADMIN),
                account(2, UserStatus.ACTIVE, Instant.now(), Roles.MODERATOR),
                account(6, UserStatus.ACTIVE, Instant.now(), Roles.SUPPORT)));

        assertEquals(0, backfill.publishOnce());

        verify(outbox, never()).identityBackfilled(any(), any(), anyString());
    }

    @Test
    @DisplayName("un compte qui n'a jamais ouvert de session est écarté")
    void anAccountThatNeverSignedInIsSkipped() {
        when(marks.existsById(anyString())).thenReturn(false);
        when(users.findAll()).thenReturn(List.of(account(1, UserStatus.ACTIVE, null, Roles.USER)));

        assertEquals(0, backfill.publishOnce());

        verify(outbox, never()).identityBackfilled(any(), any(), anyString());
    }

    @Test
    @DisplayName("un compte qui s'en va n'est pas ressuscité")
    void anAccountOnItsWayOutIsNotRevived() {
        assertFalse(UserIdentityBackfill.deservesProfile(
                account(7, UserStatus.PENDING_DELETION, Instant.now(), Roles.USER)));
        assertFalse(UserIdentityBackfill.deservesProfile(
                account(8, UserStatus.DELETED, Instant.now(), Roles.USER)));
        assertTrue(UserIdentityBackfill.deservesProfile(
                account(9, UserStatus.ACTIVE, Instant.now(), Roles.USER, Roles.PARTNER)));
    }

    @Test
    @DisplayName("le rattrapage ne part qu'une fois, même après redémarrage")
    void theBackfillRunsOnlyOnce() {
        when(marks.existsById(anyString())).thenReturn(true);

        assertEquals(0, backfill.publishOnce());

        verify(users, never()).findAll();
        verify(marks, times(0)).save(any());
    }
}
