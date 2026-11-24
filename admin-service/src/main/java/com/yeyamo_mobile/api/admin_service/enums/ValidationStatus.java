package com.yeyamo_mobile.api.admin_service.enums;

public enum ValidationStatus {
    PENDING,
    UNDER_REVIEW,
    APPROVED,
    REJECTED,
    NEEDS_INFO,
    REQUIRES_CHANGES,
    CORRECTIONS_REQUIRED,
    /** Decision P3 : un partenaire approuve est suspendu, motif obligatoire. */
    SUSPENDED,
    /** Decision P3 : un partenaire suspendu est reintegre, motif obligatoire. */
    REINSTATED
}
