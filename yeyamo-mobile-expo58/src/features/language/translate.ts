import fr from '@/i18n/locales/fr.json';
import en from '@/i18n/locales/en.json';
import type { AppLanguage } from './language.mapping';

/**
 * La resolution d'une cle dans un dictionnaire (T1).
 *
 * <p>Separee du crochet et de la facade : les deux en ont besoin, et c'est la
 * seule fonction qui connait la forme des dictionnaires. `fr.json` est la
 * reference ; `en.json` porte exactement les memes cles.</p>
 */

export type TranslateValues = Record<string, string | number>;

// Each dictionary must be assignable to the other, including nested keys.
const DICTIONARIES: Record<AppLanguage, typeof fr & typeof en> = { fr, en };

/**
 * Les interpolations, identiques dans les deux langues.
 *
 * <p>Deux formes sont acceptees : `{{count}}`, la forme demandee pour ce lot, et
 * `{n}` ou `{time}`, deja employees par les cles `datetime.*` du dictionnaire
 * existant. Les accepter toutes deux evite de reecrire ces cles aujourd'hui.</p>
 */
function interpolate(template: string, values: TranslateValues | undefined): string {
  if (!values) return template;
  return Object.entries(values).reduce(
    (text, [name, value]) =>
      text
        .split(`{{${name}}}`).join(String(value))
        .split(`{${name}}`).join(String(value)),
    template,
  );
}

/**
 * Le choix du pluriel.
 *
 * <p>Une cle peut porter deux formes, `key.one` et `key.other`. Avec un
 * `count`, c'est la forme qui convient qui est lue. Les deux langues suivent la
 * meme regle : une seule chose pour 1, l'autre forme sinon -- ce qui vaut pour
 * « 1 personne / 3 personnes » comme pour « 1 person / 3 people ».</p>
 *
 * <p>Zero prend la forme `other` : « 0 personne » n'est pas du francais usuel
 * dans ce contexte, et « 0 people » est l'anglais attendu.</p>
 */
function pluralKey(key: string, values: TranslateValues | undefined): string {
  if (!values || typeof values.count !== 'number') return key;
  return `${key}.${values.count === 1 ? 'one' : 'other'}`;
}

function lookup(language: AppLanguage, key: string): string | undefined {
  const dictionary = DICTIONARIES[language] as Record<string, unknown> | undefined;
  const value = key.split('.').reduce<unknown>((current, part) => {
    if (current && typeof current === 'object' && Object.prototype.hasOwnProperty.call(current, part)) {
      return (current as Record<string, unknown>)[part];
    }
    return undefined;
  }, dictionary);
  return typeof value === 'string' ? value : undefined;
}

/**
 * La phrase de cette cle, dans cette langue.
 *
 * <p>Une cle introuvable rend la cle elle-meme, comme avant : c'est visible a
 * l'ecran, donc diagnosticable, et cela ne masque jamais un texte manquant par
 * une phrase inventee. `errors.ts` s'appuie sur ce comportement exact.</p>
 */
export function translateIn(language: AppLanguage, key: string, values?: TranslateValues): string {
  const withPlural = pluralKey(key, values);
  const found = lookup(language, withPlural)
    ?? (withPlural === key ? undefined : lookup(language, key))
    // Le francais est la reference : une cle absente de l'anglais s'y replie.
    ?? (language === 'en' ? lookup('fr', withPlural) ?? lookup('fr', key) : undefined);
  return found === undefined ? key : interpolate(found, values);
}
