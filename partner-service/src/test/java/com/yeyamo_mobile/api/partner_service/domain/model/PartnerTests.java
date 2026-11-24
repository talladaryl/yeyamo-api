package com.yeyamo_mobile.api.partner_service.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PartnerTests {
    @Test
    void startsAsDraft() {
        Partner p = Partner.create("42", "Yeyamo SARL", BusinessType.COMPANY, "contact@yeyamo.test");
        assertThat(p.getId()).isNotNull();
        assertThat(p.getStatus()).isEqualTo(PartnerStatus.DRAFT);
        assertThat(p.canEditDocuments()).isTrue();
    }

    /** Le numero d'enregistrement n'est plus exige : la P2 ne collecte plus RCCM ni NIU. */
    @Test
    void submissionNoLongerRequiresRegistrationNumber() {
        Partner p = Partner.create("42", "Yeyamo", BusinessType.COMPANY, "c@y.test");
        p.submit();
        assertThat(p.getStatus()).isEqualTo(PartnerStatus.SUBMITTED);
        assertThat(p.getSubmittedAt()).isNotNull();
        assertThat(p.getRegistrationNumber()).isNull();
    }

    /** Une fois parti en examen, le dossier se ferme aux pieces. */
    @Test
    void documentsLockOnceSubmitted() {
        Partner p = Partner.create("42", "Yeyamo", BusinessType.COMPANY, "c@y.test");
        p.submit();
        assertThat(p.canEditDocuments()).isFalse();
        assertThatThrownBy(p::submit).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void approvalOnlyAfterSubmission() {
        Partner p = Partner.create("42", "Yeyamo", BusinessType.COMPANY, "c@y.test");
        assertThatThrownBy(() -> p.review(PartnerStatus.APPROVED, null, 10)).isInstanceOf(IllegalStateException.class);
        p.update("Yeyamo", null, BusinessType.COMPANY, null, null, "c@y.test", null, null, null);
        p.submit();
        p.review(PartnerStatus.UNDER_REVIEW, null, 10);
        p.review(PartnerStatus.APPROVED, "OK", 5);
        assertThat(p.isPublic()).isTrue();
        assertThat(p.getVerifiedAt()).isNotNull();
    }
}
