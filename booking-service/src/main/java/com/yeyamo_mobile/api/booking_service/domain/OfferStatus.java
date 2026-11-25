package com.yeyamo_mobile.api.booking_service.domain;

/** Une offre naît en brouillon, se publie, et peut être retirée du catalogue. */
public enum OfferStatus {
    DRAFT,
    PUBLISHED,
    ARCHIVED
}
