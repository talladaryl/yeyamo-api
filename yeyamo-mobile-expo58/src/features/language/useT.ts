import { useCallback } from 'react';
import { useLanguageStore } from './language.store';
import { translateIn, type TranslateValues } from './translate';
import type { AppLanguage } from './language.mapping';

/**
 * La traduction, abonnee au store (T1).
 *
 * <p>C'est ce crochet qui rend le basculement IMMEDIAT : il lit `language` dans
 * le store Zustand, donc tout composant qui l'appelle se re-rend au changement.
 * L'ancienne facade `i18n.t` est une simple fonction : elle rend la bonne
 * phrase, mais ne declenche aucun rendu. Les ecrans traduits passent donc par
 * `useT`, jamais par `i18n.t`.</p>
 *
 * @example
 *   const t = useT();
 *   <Text>{t('auth.login.title')}</Text>
 *   <Text>{t('booking.guests', { count: 3 })}</Text>
 */
export function useT(): (key: string, values?: TranslateValues) => string {
  const language = useLanguageStore((state) => state.language);
  return useCallback(
    (key: string, values?: TranslateValues) => translateIn(language, key, values),
    [language],
  );
}

/** La langue affichee, pour un composant qui en a besoin telle quelle. */
export function useAppLanguage(): AppLanguage {
  return useLanguageStore((state) => state.language);
}

type DictionaryKeys<T> = {
  [K in keyof T & string]: T[K] extends string | { one: string; other: string }
    ? K
    : `${K}.${DictionaryKeys<T[K]>}`
}[keyof T & string];

export type TranslationKey = DictionaryKeys<typeof import('@/i18n/locales/fr.json')>;

// Même crochet, avec contrôle des clés pour les écrans migrés.
export const useTypedT: () => (key: TranslationKey, values?: TranslateValues) => string = useT;
