import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { useInterestsStore } from '@/features/interests/interests.store';
import { MOCK_USER_SETTINGS } from './mockData';
import { settingsApi, type BackendUserProfile, type UpdateBackendLocation, type UpdateBackendProfile } from './settings.api';
import type { ProfileSettings } from './types';

function useDemoMode() {
  return useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
}

function profileKey(isDemo: boolean, viewerId?: string | number | null) {
  return ['settings', isDemo ? 'demo' : 'backend', String(viewerId ?? 'anonymous'), 'profile'] as const;
}

function mapProfile(profile: BackendUserProfile, username: string, interests: string[]): ProfileSettings {
  return {
    avatar_url: profile.avatarUrl,
    display_name: profile.displayName,
    /*
     * T2-D 1.2. L'identifiant du SERVEUR d'abord.
     *
     * Le `username` passé en argument est celui que `auth.service.ts:22-25`
     * calcule sur le téléphone à partir du nom d'affichage, avec le repli
     * littéral « Explorateur » — d'où « @explorateur ». Un identifiant calculé
     * localement ne peut être ni unique, ni stable, ni servir de lien : deux
     * comptes du même nom obtenaient le même, et un changement de nom le
     * changeait en silence.
     *
     * Le calcul local reste le repli tant qu'un compte n'a pas encore reçu son
     * identifiant du rattrapage : aucune régression, et l'écran n'affiche jamais
     * de vide.
     */
    username: profile.username ?? username,
    bio: profile.bio,
    country_code: profile.countryCode,
    city_id: profile.cityId,
    timezone: profile.timezone,
    // Interests are an Explorer preference until the profile contract exposes them.
    interests,
    // CP 3.1. Le badge de son PROPRE profil : il manquait jusqu'ici, parce que
    // `GET /users/me` ne portait pas la certification.
    certified: profile.certified === true,
  };
}

export function useProfileSettings() {
  const isDemo = useDemoMode();
  const authUser = useAuthStore((state) => state.user);
  const interests = useInterestsStore((state) => state.selectedInterestIds);
  return useQuery({
    queryKey: profileKey(isDemo, authUser?.id),
    enabled: Boolean(authUser),
    queryFn: async (): Promise<ProfileSettings> => {
      if (isDemo) return MOCK_USER_SETTINGS.profile;
      return mapProfile(await settingsApi.getProfile(), authUser?.username ?? '', interests);
    },
    placeholderData: isDemo ? MOCK_USER_SETTINGS.profile : undefined,
  });
}

export function useUpdateProfileSettings() {
  const isDemo = useDemoMode();
  const queryClient = useQueryClient();
  const updateAuthUser = useAuthStore((state) => state.updateUser);
  const interests = useInterestsStore((state) => state.selectedInterestIds);
  return useMutation({
    mutationFn: async (profile: ProfileSettings) => {
      if (isDemo) return profile;
      const current = await settingsApi.getProfile();
      const input: UpdateBackendProfile = {
        displayName: profile.display_name,
        avatarUrl: profile.avatar_url,
        bio: profile.bio,
        language: current.language,
        visibility: current.visibility,
      };
      return mapProfile(await settingsApi.updateProfile(input), profile.username, interests);
    },
    onSuccess: (profile) => {
      queryClient.setQueryData(profileKey(isDemo, useAuthStore.getState().user?.id), profile);
      updateAuthUser({ display_name: profile.display_name, avatar_url: profile.avatar_url });
      void queryClient.invalidateQueries({ queryKey: ['profile'] });
      void queryClient.invalidateQueries({ queryKey: ['social'] });
      void queryClient.invalidateQueries({ queryKey: ['feed'] });
      void queryClient.invalidateQueries({ queryKey: ['stories'] });
      void queryClient.invalidateQueries({ queryKey: ['story'] });
      void queryClient.invalidateQueries({ queryKey: ['chat'] });
    },
  });
}

/** Updates only documented location IDs. It does not invent a text city/region API. */
export function useUpdateProfileLocation() {
  const isDemo = useDemoMode();
  const queryClient = useQueryClient();
  const authUser = useAuthStore((state) => state.user);
  const interests = useInterestsStore((state) => state.selectedInterestIds);
  return useMutation({
    mutationFn: async (input: UpdateBackendLocation) => {
      if (isDemo) {
        return { ...MOCK_USER_SETTINGS.profile, country_code: input.countryCode, city_id: input.cityId ?? null, timezone: input.timezone ?? null };
      }
      return mapProfile(await settingsApi.updateLocation(input), authUser?.username ?? '', interests);
    },
    onSuccess: (profile) => {
      queryClient.setQueryData(profileKey(isDemo), profile);
      void queryClient.invalidateQueries({ queryKey: ['countries', 'profile'] });
      void queryClient.invalidateQueries({ queryKey: ['profile'] });
    },
  });
}
