package com.yeyamo_mobile.api.ads_delivery_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ads_delivery_service.infrastructure.persistence.SpringDataAdDeliveryRecordRepository;

/** L'anonymisation des diffusions publicitaires d'un compte supprimé. */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";

    private SpringDataAdDeliveryRecordRepository deliveries;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        deliveries = mock(SpringDataAdDeliveryRecordRepository.class);
        when(deliveries.anonymiseByUserId(anyString())).thenReturn(53);
        service = new AccountLifecycleService(deliveries);
    }

    @Test
    void theIdentifierIsRemovedButTheRowsStay() {
        assertEquals(53, service.erase(USER));

        // Anonymisation et non suppression : les annonceurs ont payé pour des
        // impressions réelles, les lignes et les comptages doivent rester.
        verify(deliveries).anonymiseByUserId(USER);
        verify(deliveries, never()).deleteAll();
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertEquals(0, service.erase(null));
        assertEquals(0, service.erase("   "));
        verify(deliveries, never()).anonymiseByUserId(anyString());
    }

    @Test
    void replayingFindsNothingLeft() {
        // La mise à jour ne porte que sur les lignes qui ont encore
        // l'identifiant : un second passage n'en trouve plus aucune.
        when(deliveries.anonymiseByUserId(USER)).thenReturn(53, 0);

        assertEquals(53, service.erase(USER));
        assertEquals(0, service.erase(USER));
    }
}
