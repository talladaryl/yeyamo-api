package com.yeyamo_mobile.api.booking_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;

/**
 * T2-B 3.1. Les offres d'un lieu.
 *
 * <p><strong>Le defaut corrige.</strong> {@code GET /api/v1/offers} n'acceptait
 * que le type d'offre : la fiche d'un lieu n'avait donc AUCUN moyen de retrouver
 * ses offres, et n'en montrait aucune.</p>
 *
 * <p>Les conditions de visibilite ne changent pas : la requete par lieu reprend
 * exactement celles de la liste publique -- offre publiee, partenaire approuve,
 * au moins un creneau futur ouvert et non complet. Une offre expiree ou epuisee
 * reste donc invisible sur la fiche du lieu aussi.</p>
 *
 * <p><strong>Ce test echouait avant la correction</strong> : ni le parametre, ni
 * la requete n'existaient.</p>
 */
class OffersByPlaceVisibilityTest {

    private final BookableOfferRepository offers = mock(BookableOfferRepository.class);

    /**
     * Seule la lecture publique est exercee ici : {@code published(...)} ne
     * sollicite aucun des autres collaborateurs, qui sont donc des doublures
     * inertes.
     */
    private OfferService service() {
        return new OfferService(offers,
                mock(com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferMediaRepository.class),
                mock(com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository.class),
                mock(com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository.class),
                mock(com.yeyamo_mobile.api.booking_service.partner.PartnerStatusGuard.class),
                mock(com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort.class),
                null, null);
    }

    @Test
    @DisplayName("un lieu demandé interroge la requête par lieu, et elle seule")
    void aRequestedPlaceUsesThePlaceQuery() {
        UUID placeId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        Page<BookableOfferEntity> empty = new PageImpl<>(List.of());
        when(offers.findPublishedWithOpenSlotsOfPlace(eq(OfferStatus.PUBLISHED), eq(placeId), any(Instant.class), eq(pageable)))
                .thenReturn(empty);

        service().published(null, placeId, pageable);

        verify(offers).findPublishedWithOpenSlotsOfPlace(eq(OfferStatus.PUBLISHED), eq(placeId), any(Instant.class), eq(pageable));
        verify(offers, never()).findPublishedWithOpenSlots(any(), any(), any());
        verify(offers, never()).findPublishedWithOpenSlotsOfKind(any(), any(), any(), any());
    }

    @Test
    @DisplayName("sans lieu, la liste publique est inchangée")
    void withoutAPlaceThePublicListIsUnchanged() {
        Pageable pageable = PageRequest.of(0, 20);
        when(offers.findPublishedWithOpenSlots(eq(OfferStatus.PUBLISHED), any(Instant.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        service().published(null, null, pageable);

        verify(offers).findPublishedWithOpenSlots(eq(OfferStatus.PUBLISHED), any(Instant.class), eq(pageable));
        verify(offers, never()).findPublishedWithOpenSlotsOfPlace(any(), any(), any(), any());
    }

    @Test
    @DisplayName("le filtre par type reste disponible quand aucun lieu n'est demandé")
    void theKindFilterStillWorks() {
        Pageable pageable = PageRequest.of(0, 20);
        when(offers.findPublishedWithOpenSlotsOfKind(eq(OfferStatus.PUBLISHED), eq(OfferKind.TABLE), any(Instant.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        service().published(OfferKind.TABLE, null, pageable);

        verify(offers).findPublishedWithOpenSlotsOfKind(eq(OfferStatus.PUBLISHED), eq(OfferKind.TABLE), any(Instant.class), eq(pageable));
    }

    @Test
    @DisplayName("l'ancienne signature continue de fonctionner")
    void theLegacySignatureStillWorks() {
        Pageable pageable = PageRequest.of(0, 20);
        when(offers.findPublishedWithOpenSlots(eq(OfferStatus.PUBLISHED), any(Instant.class), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        assertThat(service().published(null, pageable).getContent()).isEmpty();
    }
}
