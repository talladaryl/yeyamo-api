import { useLanguageStore, type ChosenOrigin } from '@/features/language/language.store';
import type { AppLanguage } from '@/features/language/language.mapping';
import { APP_LANGUAGES } from '@/features/language/language.mapping';

/**
 * Un simple relais vers le store (T1).
 *
 * <p><strong>Ce qu'il faisait.</strong> `useState(getCurrentLanguage())` : une
 * COPIE locale par composant. Deux ecrans montes avaient deux langues
 * independantes, et changer l'une ne mettait pas l'autre a jour.</p>
 *
 * <p>Il n'y a plus aucun etat local ici. Le crochet lit le store, donc tout
 * composant qui l'emploie se re-rend au changement de langue.</p>
 */
export function useLanguage() {
  const currentLanguage = useLanguageStore((state) => state.language);
  const setLanguage = useLanguageStore((state) => state.setLanguage);

  return {
    currentLanguage,
    /** Par defaut `settings` : c'est l'usage historique de ce crochet. */
    changeLanguage: (language: AppLanguage, origin: ChosenOrigin = 'settings') =>
      setLanguage(language, origin),
    isRTL: false,
    availableLanguages: APP_LANGUAGES,
  };
}
