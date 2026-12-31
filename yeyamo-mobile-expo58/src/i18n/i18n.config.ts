import { currentLanguage, useLanguageStore } from '@/features/language/language.store';
import { translateIn, type TranslateValues } from '@/features/language/translate';
import type { AppLanguage } from '@/features/language/language.mapping';

/**
 * La facade historique (T1).
 *
 * <p><strong>Ce qu'elle etait.</strong> Une variable de module plus une fonction
 * qui l'affectait. `saveLanguage` ne sauvegardait rien malgre son nom, rien
 * n'etait persiste, et aucun ecran ne se re-rendait.</p>
 *
 * <p><strong>Ce qu'elle est.</strong> Une vue sur `useLanguageStore`, la source
 * unique. Elle est CONSERVEE pour ne pas casser les 23 consommateurs existants
 * pendant la transition : ils rendent desormais la bonne phrase, dans la langue
 * courante et persistee.</p>
 *
 * <p><strong>Sa limite, et elle est volontaire.</strong> `i18n.t` reste une
 * fonction : elle ne declenche aucun rendu. Un ecran qui doit suivre un
 * changement de langue a l'instant meme passe par `useT()`. Tout nouvel ecran
 * traduit emploie `useT` ; cette facade n'est qu'un pont.</p>
 */

export function getCurrentLanguage(): AppLanguage {
  return currentLanguage();
}

/**
 * Change la langue, comme avant, mais pour de vrai.
 *
 * <p>L'origine est `settings` : c'est le seul appelant historique, l'ecran
 * Profil > Parametres > Langue. Le choix est donc persiste ET pousse au profil
 * serveur.</p>
 */
export const saveLanguage = async (language: AppLanguage): Promise<void> => {
  await useLanguageStore.getState().setLanguage(language, 'settings');
};

function translate(key: string, values?: TranslateValues): string {
  return translateIn(currentLanguage(), key, values);
}

const i18n = {
  get language() {
    return currentLanguage();
  },
  t: translate,
  changeLanguage: saveLanguage,
  dir: () => 'ltr' as const,
};

export default i18n;
