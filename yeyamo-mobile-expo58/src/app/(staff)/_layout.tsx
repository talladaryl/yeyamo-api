import { Stack } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';

/**
 * L'espace de l'équipe de contrôle — SANS garde partenaire (T2-C 6.3).
 *
 * <p><strong>Le défaut corrigé.</strong> L'écran de scan vivait à
 * `(partner-dashboard)/event/{id}/ticket-scans`, et le layout de ce groupe rend
 * `<PartnerStatusScreen />` dès que `canUsePartnerFeatures` est faux
 * (`(partner-dashboard)/_layout.tsx:27`). Un explorateur membre d'une équipe de
 * contrôle y arrivait donc sur l'écran du dossier partenaire : c'est C6. Le garde
 * est juste pour le tableau de bord ; l'écran était simplement dans le mauvais
 * groupe.</p>
 *
 * <p>Ce groupe n'a aucune garde de type de compte. Le droit de contrôle dépend du
 * RÔLE DANS L'ÉQUIPE DE L'ÉVÉNEMENT, et c'est le serveur qui l'applique :
 * `GET /tickets/staff/me/events` ne rend que les événements où l'appelant a une
 * affectation active, et `ScanService.isStaffAuthorized` refuse tout scan hors de
 * ces événements.</p>
 */
export default function StaffLayout() {
  const colors = useThemeStore((state) => state.colors);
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
