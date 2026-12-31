/**
 * La correspondance entre la langue du mobile et celle du serveur (T1).
 *
 * <p>Un seul endroit. `user-service` porte `enum Language { FRENCH, ENGLISH }`
 * (`Language.java:3`) ; le mobile parle `'fr'` et `'en'`. Chaque traduction
 * dans un sens ou dans l'autre passe par ici, pour qu'il n'existe jamais deux
 * tables qui divergent.</p>
 */

export type AppLanguage = 'fr' | 'en';

/** Ce que `user-service` accepte et renvoie. */
export type ServerLanguage = 'FRENCH' | 'ENGLISH';

export const APP_LANGUAGES: readonly AppLanguage[] = ['fr', 'en'] as const;

/** La langue par defaut : le francais, comme la colonne `language` du profil. */
export const DEFAULT_LANGUAGE: AppLanguage = 'fr';

const TO_SERVER: Record<AppLanguage, ServerLanguage> = {
  fr: 'FRENCH',
  en: 'ENGLISH',
};

const FROM_SERVER: Record<ServerLanguage, AppLanguage> = {
  FRENCH: 'fr',
  ENGLISH: 'en',
};

/** Vrai si cette valeur est une langue que l'application sait afficher. */
export function isAppLanguage(value: unknown): value is AppLanguage {
  return value === 'fr' || value === 'en';
}

/** Vrai si le serveur a bien dit quelque chose que l'on sait traduire. */
export function isServerLanguage(value: unknown): value is ServerLanguage {
  return typeof value === 'string'
    && (value.toUpperCase() === 'FRENCH' || value.toUpperCase() === 'ENGLISH');
}

export function toServerLanguage(language: AppLanguage): ServerLanguage {
  return TO_SERVER[language];
}

/**
 * La langue du profil serveur, ramenee a celle de l'application.
 *
 * <p>Toute valeur inattendue rend `'fr'` et laisse une trace. Le serveur ne
 * connait aujourd'hui que deux valeurs, mais l'enumeration peut grandir sans
 * que le mobile soit redeploye : ce jour-la, l'application affiche le francais
 * plutot que de planter, et la trace dit qu'une valeur inconnue circule.</p>
 *
 * <p>La trace ne porte QUE la valeur reçue, qui est un code de langue : ni
 * identifiant de compte, ni donnee personnelle.</p>
 */
export function fromServerLanguage(value: unknown): AppLanguage {
  if (typeof value === 'string') {
    const upper = value.toUpperCase();
    if (upper === 'FRENCH' || upper === 'ENGLISH') {
      return FROM_SERVER[upper as ServerLanguage];
    }
  }
  if (value !== null && value !== undefined) {
    console.info('LANGUAGE_UNKNOWN_FROM_SERVER', JSON.stringify({ received: String(value).slice(0, 20) }));
  }
  return DEFAULT_LANGUAGE;
}

/**
 * La langue deduite d'un identifiant de locale d'appareil.
 *
 * <p>La regle demandee : tout ce qui commence par `en` donne l'anglais, le
 * reste donne le francais. `en-US`, `en_GB`, `EN` comptent donc tous comme de
 * l'anglais.</p>
 */
export function fromDeviceLocale(locale: string | null | undefined): AppLanguage {
  if (typeof locale !== 'string') return DEFAULT_LANGUAGE;
  return locale.trim().toLowerCase().startsWith('en') ? 'en' : DEFAULT_LANGUAGE;
}
