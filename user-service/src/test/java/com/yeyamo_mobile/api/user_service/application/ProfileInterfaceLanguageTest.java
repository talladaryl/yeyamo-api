package com.yeyamo_mobile.api.user_service.application;

import com.yeyamo_mobile.api.user_service.domain.model.*;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProfileInterfaceLanguageTest {
    @Test void readOnlyLookupUsesInterfaceLanguageAndDoesNotCreateMissingProfiles() {
        var repository = mock(UserProfileRepository.class);
        var profile = mock(UserProfile.class);
        when(repository.findByAuthUserId("5")).thenReturn(Optional.of(profile));
        when(profile.getPreferredLanguageCode()).thenReturn("fr");
        when(profile.getLanguage()).thenReturn(Language.ENGLISH, Language.FRENCH);
        var service = new UserProfileService(repository, null);
        assertEquals(Optional.of("en"), service.interfaceLanguage("5"));
        assertEquals(Optional.of("fr"), service.interfaceLanguage("5"));
        assertTrue(service.interfaceLanguage("1").isEmpty());
        verify(repository, times(2)).findByAuthUserId("5");
        verify(repository).findByAuthUserId("1");
        verifyNoMoreInteractions(repository);
    }
}
