package com.yeyamo_mobile.api.auth_service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * T2-A 4.2 c. Une seule source de verite pour le pays : le profil.
 *
 * <p>En production, le compte auth 4 porte {@code CM} et son profil
 * {@code BJ} : rien ne rapprochait les deux copies. Ce consommateur recopie,
 * dans un seul sens, et jamais un effacement.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : le
 * consommateur n'existait pas.</p>
 */
class UserCountrySyncConsumerTests {
    private UserRepository users;
    private UserCountrySyncConsumer consumer;
    private User account;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        consumer = new UserCountrySyncConsumer(new ObjectMapper(), users);
        account = new User();
        account.setId(4L);
        account.setCountryCode("CM");
        when(users.findById(4L)).thenReturn(Optional.of(account));
    }

    private static String event(String type, String payload) {
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"eventType\":\"" + type
                + "\",\"eventVersion\":1,\"payload\":" + payload + "}";
    }

    @Test
    @DisplayName("le pays du profil remplace celui du compte")
    void theProfileCountryWins() throws Exception {
        consumer.consume(event("profile.location_updated",
                "{\"authUserId\":\"4\",\"countryCode\":\"BJ\",\"cityId\":null}"));

        assertEquals("BJ", account.getCountryCode());
        verify(users).save(account);
    }

    @Test
    @DisplayName("l'autre nom du même événement est accepté")
    void theLegacyEventNameIsAlsoAccepted() throws Exception {
        consumer.consume(event("UserLocationUpdated",
                "{\"authUserId\":\"4\",\"countryCode\":\"SN\"}"));

        assertEquals("SN", account.getCountryCode());
    }

    @Test
    @DisplayName("un pays absent n'efface jamais celui du compte")
    void anAbsentCountryNeverErasesTheAccountOne() throws Exception {
        consumer.consume(event("profile.location_updated",
                "{\"authUserId\":\"4\",\"countryCode\":null,\"cityId\":null}"));

        assertEquals("CM", account.getCountryCode());
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("un pays identique n'écrit rien")
    void anIdenticalCountryWritesNothing() throws Exception {
        consumer.consume(event("profile.location_updated",
                "{\"authUserId\":\"4\",\"countryCode\":\"CM\"}"));

        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("la ville suit, et un identifiant illisible ne fait pas échouer le lot")
    void theCityFollowsAndAMalformedIdentifierIsIgnored() throws Exception {
        UUID city = UUID.randomUUID();
        consumer.consume(event("profile.location_updated",
                "{\"authUserId\":\"4\",\"countryCode\":\"BJ\",\"cityId\":\"" + city + "\"}"));
        assertEquals(city, account.getCityId());

        account.setCityId(null);
        consumer.consume(event("profile.location_updated",
                "{\"authUserId\":\"4\",\"countryCode\":\"BJ\",\"cityId\":\"pas-un-uuid\"}"));
        assertNull(account.getCityId());
    }

    @Test
    @DisplayName("tout autre événement est ignoré")
    void everyOtherEventIsIgnored() throws Exception {
        consumer.consume(event("profile.updated", "{\"authUserId\":\"4\",\"countryCode\":\"BJ\"}"));
        consumer.consume(event("user.created", "{\"userId\":\"4\",\"countryCode\":\"BJ\"}"));

        assertEquals("CM", account.getCountryCode());
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("un compte inconnu ne fait rien échouer")
    void anUnknownAccountIsHarmless() throws Exception {
        when(users.findById(99L)).thenReturn(Optional.empty());

        consumer.consume(event("profile.location_updated",
                "{\"authUserId\":\"99\",\"countryCode\":\"BJ\"}"));

        verify(users, never()).save(any());
    }
}
