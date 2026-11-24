package com.yeyamo_mobile.api.referral_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralCodeEntity;
import com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralCodeRepository;
import com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralInvitationRepository;

/**
 * Le parrainage d'un compte supprimé.
 *
 * <p>Rien n'est supprimé, et la base l'interdit : {@code referral_history}
 * porte un déclencheur qui refuse UPDATE et DELETE, et les attributions sont
 * référencées par des clés étrangères non nulles appartenant à des tiers. Ces
 * tests fixent donc ce que le service fait vraiment : désactiver les codes, et
 * détacher la seule colonne nullable.</p>
 */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";

    private ReferralCodeRepository codes;
    private ReferralInvitationRepository invitations;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        codes = mock(ReferralCodeRepository.class);
        invitations = mock(ReferralInvitationRepository.class);
        when(codes.findByOwnerUserId(anyString())).thenReturn(List.of());
        when(codes.save(any(ReferralCodeEntity.class))).thenAnswer(call -> call.getArgument(0));
        when(invitations.detachInvitedUser(anyString())).thenReturn(2);
        service = new AccountLifecycleService(codes, invitations);
    }

    @Test
    void theCodesAreDisabledSoNobodyCanUseThemAgain() {
        ReferralCodeEntity code = ReferralCodeEntity.create("YEYAMO1", USER, 10, null);
        when(codes.findByOwnerUserId(USER)).thenReturn(List.of(code));

        assertEquals(1, service.erase(USER));

        assertFalse(code.usableAt(Instant.now()));
        verify(codes).save(code);
        // Jamais supprimés : referral_invitations.code_id et
        // referral_attributions.code_id sont NOT NULL REFERENCES sans cascade.
        verify(codes, never()).delete(any(ReferralCodeEntity.class));
    }

    @Test
    void theInvitedHalfIsDetached() {
        service.erase(USER);

        // invited_user_id est nullable, inviter_user_id ne l'est pas : seule
        // cette moitié peut être anonymisée sans casser la ligne, qui
        // appartient aussi à l'invitant.
        verify(invitations).detachInvitedUser(USER);
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertEquals(0, service.erase(null));
        verify(codes, never()).findByOwnerUserId(anyString());
    }

    @Test
    void replayingIsHarmless() {
        ReferralCodeEntity code = ReferralCodeEntity.create("YEYAMO1", USER, 10, null);
        when(codes.findByOwnerUserId(USER)).thenReturn(List.of(code));

        service.erase(USER);
        // disable() sur un code déjà désactivé ne change rien.
        service.erase(USER);

        assertFalse(code.usableAt(Instant.now()));
    }
}
