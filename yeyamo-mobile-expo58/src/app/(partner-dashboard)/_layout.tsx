import { Stack } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';
import { PartnerStatusScreen } from '@/components/partner-dashboard/PartnerStatusScreen';
import { usePartnerAccess } from '@/features/partner-dashboard/usePartnerAccess';
import { usePartnerRoleSync } from '@/features/auth/usePartnerRoleSync';

/**
 * Le garde de l'espace partenaire (C3 M1.2).
 *
 * <p>Il vit dans le layout du groupe, et non dans chacun des trente-trois ecrans :
 * c'est ce qui rend la regle verifiable. Tant que `canUsePartnerFeatures` est faux,
 * ce layout ne rend PAS de navigateur, donc aucun ecran enfant n'est monte -- ni par
 * le menu, ni par un lien profond, ni par une route tapee a la main. Et comme aucun
 * enfant n'est monte, aucune requete reservee aux partenaires ne part : c'est ce qui
 * ferme les sept `GET /places/me` en 403 que Daryl a mesures, declenches par
 * `usePartnerStatistics` depuis `dashboard.tsx`.</p>
 *
 * <p>`usePartnerRoleSync` est monte ici plutot que dans le tableau de bord : il doit
 * tourner meme quand le tableau de bord n'est pas rendu, puisque c'est precisement
 * lui qui fait entrer le role `PARTNER` dans le jeton apres une approbation.</p>
 */
export default function PartnerDashboardLayout() {
  const colors = useThemeStore((state) => state.colors);
  const access = usePartnerAccess();
  usePartnerRoleSync(access.status);

  if (!access.canUsePartnerFeatures) return <PartnerStatusScreen />;

  return (
    <Stack
      screenOptions={{
        headerShown: false,
        animation: 'slide_from_right',
        contentStyle: { backgroundColor: colors.background },
      }}
    />
  );
}
