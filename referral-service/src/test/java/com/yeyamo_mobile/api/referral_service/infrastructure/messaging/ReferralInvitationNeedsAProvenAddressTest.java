package com.yeyamo_mobile.api.referral_service.infrastructure.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.referral_service.application.ReferralApplicationService;

/**
 * H2 1.4 - Un parrainage ne s'attribue que sur une adresse PROUVEE.
 *
 * <p><strong>Le meme defaut que l'invitation d'equipe, trouve ailleurs.</strong>
 * En cherchant qui d'autre, dans le depot, accorde quelque chose sur la foi
 * d'une adresse recue par evenement, on tombe sur
 * {@code ReferralApplicationService.onUserCreated} : il apparie une invitation
 * {@code PENDING} sur l'empreinte de l'adresse, l'accepte et attribue le
 * parrainage. Il etait declenche par {@code user.created}, qui part a
 * l'inscription ({@code AuthService:204}), AVANT la verification
 * ({@code :205}).</p>
 *
 * <p><strong>Ce que cela permettait.</strong> S'inscrire avec l'adresse de
 * quelqu'un d'autre detournait son parrainage : l'invitation passait en
 * {@code ACCEPTED} au profit de l'usurpateur et le vrai invite, en s'inscrivant
 * ensuite, ne trouvait plus rien -- la requete ne cherche que des invitations
 * {@code PENDING}. Le parrain, lui, etait credite pour un filleul qui n'est pas
 * le sien.</p>
 *
 * <p>Voir {@code InvitationNotConsumedBeforeEmailVerificationTest}
 * (ticket-service) et {@code EmailProofIsPublishedTest} (auth-service).</p>
 */
class ReferralInvitationNeedsAProvenAddressTest {

    private ReferralApplicationService service;
    private ProcessedEventRepository processed;
    private ReferralEventConsumer consumer;

    @BeforeEach
    void setUp() {
        service = mock(ReferralApplicationService.class);
        processed = mock(ProcessedEventRepository.class);
        when(processed.existsById(any())).thenReturn(false);
        consumer = new ReferralEventConsumer(new ObjectMapper(), service, processed);
    }

    @Test
    @DisplayName("Une inscription dont l'adresse n'est pas prouvee n'attribue aucun parrainage")
    void anUnprovenAddressAttributesNothing() throws Exception {
        consumer.consume(event("user.created", "{\"userId\":\"u1\",\"email\":\"a@exemple.test\","
                + "\"emailVerified\":false}"));

        verify(service, never()).onUserCreated(any(), any(), any(), any());
    }

    /**
     * Un evenement d'avant ce lot, sans le champ, n'attribue rien non plus.
     *
     * <p>Absence de preuve n'est pas preuve. L'invitation reste {@code PENDING}
     * et sera honoree a la verification de l'adresse.</p>
     */
    @Test
    @DisplayName("Un evenement sans le champ emailVerified n'attribue aucun parrainage")
    void anEventWithoutTheFieldAttributesNothing() throws Exception {
        consumer.consume(event("user.created", "{\"userId\":\"u1\",\"email\":\"a@exemple.test\"}"));

        verify(service, never()).onUserCreated(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Une inscription OAuth, adresse deja prouvee, attribue le parrainage")
    void aProvenAddressAtCreationAttributesTheReferral() throws Exception {
        consumer.consume(event("user.created", "{\"userId\":\"u1\",\"email\":\"a@exemple.test\","
                + "\"emailVerified\":true}"));

        verify(service).onUserCreated(any(), eq("u1"), eq("a@exemple.test"), isNull());
    }

    @Test
    @DisplayName("La verification de l'adresse, plus tard, attribue le parrainage")
    void verifyingTheAddressLaterAttributesTheReferral() throws Exception {
        consumer.consume(event("user.email_verified", "{\"userId\":\"u1\",\"email\":\"a@exemple.test\","
                + "\"emailVerified\":true,\"status\":\"ACTIVE\"}"));

        verify(service).onUserCreated(any(), eq("u1"), eq("a@exemple.test"), isNull());
    }

    /**
     * {@code profile.created} ne transporte plus d'adresse depuis T2-A.
     *
     * <p>La branche ne s'y declenche donc pas ; la preuve est exigee quand meme,
     * pour que reintroduire le champ ne rouvre pas la faille en silence.</p>
     */
    @Test
    @DisplayName("Un profil cree sans preuve n'attribue aucun parrainage")
    void aProfileCreatedWithoutProofAttributesNothing() throws Exception {
        consumer.consume(event("profile.created", "{\"userId\":\"u1\",\"email\":\"a@exemple.test\"}"));

        verify(service, never()).onUserCreated(any(), any(), any(), any());
    }

    private static String event(String type, String payload) {
        return "{\"eventId\":\"33333333-3333-3333-3333-333333333333\",\"eventType\":\"" + type
                + "\",\"eventVersion\":1,\"payload\":" + payload + "}";
    }
}
