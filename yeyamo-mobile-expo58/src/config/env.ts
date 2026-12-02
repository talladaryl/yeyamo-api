import Constants from 'expo-constants';
import { Platform } from 'react-native';

/**
 * Le contrat d'environnement de l'application, en un seul endroit.
 *
 * <p>Toutes les variables `EXPO_PUBLIC_*` que `src/` utilise sont declarees
 * ici, typees, et validees **au demarrage**. Une variable obligatoire absente
 * en `production` ou en `preview` arrete le demarrage avec la liste complete de
 * ce qui manque, au lieu de produire un plantage plus loin, sur un ecran sans
 * rapport.</p>
 *
 * <p>Aucune valeur sensible n'est ecrite dans ce fichier : seuls des **noms**
 * de variables. Les valeurs viennent de l'environnement — des variables EAS
 * pour les builds, d'un `.env.local` non commite en developpement.</p>
 */

export type AppEnvironment = 'development' | 'preview' | 'production';

const RAW_APP_ENV = process.env.EXPO_PUBLIC_APP_ENV ?? 'development';

/**
 * `staging` est accepte et traduit en `preview`.
 *
 * <p>L'ancien contrat parlait de `staging`, `eas.json` parle de `preview`. Un
 * build encore configure avec l'ancienne valeur ne doit pas retomber
 * silencieusement en `development`, ce qui autoriserait le trafic en clair.</p>
 */
function readAppEnvironment(raw: string): AppEnvironment {
  if (raw === 'production') return 'production';
  if (raw === 'preview' || raw === 'staging') return 'preview';
  return 'development';
}

const APP_ENV = readAppEnvironment(RAW_APP_ENV);

/** Vrai pour `production` et `preview` : les deux pointent sur l'API reelle. */
const IS_RELEASE = APP_ENV !== 'development';

const PRODUCTION_API_HOST = 'api.yeyamo.com';
const PRODUCTION_API_BASE_URL = `https://${PRODUCTION_API_HOST}`;
const PRODUCTION_MESSAGING_WS_URL = `wss://${PRODUCTION_API_HOST}/ws/messaging`;

// ---- L'adresse locale, en developpement seulement -------------------------

const metroHost = Constants.expoConfig?.hostUri?.replace(/^.*?:\/\//, '').split(':')[0];
const localHost = metroHost || (Platform.OS === 'android' ? '10.0.2.2' : '127.0.0.1');

function localUrl(configured: string | undefined, protocol: 'http' | 'ws', port: number, path = '') {
  if (configured && configured !== 'auto') return configured.replace(/\/$/, '');
  return `${protocol}://${localHost}:${port}${path}`;
}

// ---- Le recueil des manquements -------------------------------------------

/**
 * Les problemes sont accumules, puis signales ensemble.
 *
 * <p>Lever a la premiere variable manquante obligerait a relancer un build pour
 * decouvrir la suivante. La liste complete en un seul message est ce qui rend
 * la correction faisable en une fois.</p>
 */
const problems: string[] = [];

/** Une variable obligatoire en `production` et en `preview`. */
function required(name: string, value: string | undefined): string | undefined {
  const trimmed = value?.trim();
  if (!trimmed && IS_RELEASE) problems.push(`${name} est obligatoire en ${APP_ENV}`);
  return trimmed || undefined;
}

/** Une variable obligatoire sur une seule plateforme. */
function requiredOn(platform: typeof Platform.OS, name: string, value: string | undefined) {
  const trimmed = value?.trim();
  if (!trimmed && IS_RELEASE && Platform.OS === platform) {
    problems.push(`${name} est obligatoire en ${APP_ENV} sur ${platform}`);
  }
  return trimmed || undefined;
}

function releaseUrl(name: string, value: string, protocol: 'https:' | 'wss:', requiredPath: string) {
  if (!IS_RELEASE) return;
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    problems.push(`${name} n'est pas une URL valide`);
    return;
  }
  if (url.protocol !== protocol) {
    problems.push(`${name} doit commencer par ${protocol}// (trafic en clair interdit en ${APP_ENV})`);
    return;
  }
  if (url.hostname !== PRODUCTION_API_HOST) {
    problems.push(`${name} doit cibler ${PRODUCTION_API_HOST} en ${APP_ENV}`);
    return;
  }
  if (requiredPath !== '/' && url.pathname !== requiredPath) {
    problems.push(`${name} doit se terminer par ${requiredPath} en ${APP_ENV}`);
  }
}

// ---- Les valeurs ----------------------------------------------------------

const API_BASE_URL = IS_RELEASE
  ? (process.env.EXPO_PUBLIC_API_BASE_URL?.trim() || PRODUCTION_API_BASE_URL)
  : localUrl(process.env.EXPO_PUBLIC_API_BASE_URL, 'http', 8083);

const MESSAGING_WS_URL = IS_RELEASE
  ? (process.env.EXPO_PUBLIC_MESSAGING_WS_URL?.trim() || PRODUCTION_MESSAGING_WS_URL)
  : localUrl(process.env.EXPO_PUBLIC_MESSAGING_WS_URL, 'ws', 8104, '/ws/messaging');

releaseUrl('EXPO_PUBLIC_API_BASE_URL', API_BASE_URL, 'https:', '/');
releaseUrl('EXPO_PUBLIC_MESSAGING_WS_URL', MESSAGING_WS_URL, 'wss:', '/ws/messaging');

const ENV = {
  APP_ENV,
  IS_RELEASE,
  API_BASE_URL,
  MESSAGING_WS_URL,

  // Cartes. Android utilise Google et a besoin d'une cle au moment du build ;
  // iOS utilise Apple Maps et n'en demande aucune (voir
  // `src/components/maps/NativeMap.tsx`).
  GOOGLE_MAPS_ANDROID_API_KEY: requiredOn(
    'android',
    'EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY',
    process.env.EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY,
  ),

  // Connexion sociale. Le bouton Microsoft a ete retire en V1 : ses deux
  // variables ne sont plus lues nulle part.
  GOOGLE_ANDROID_CLIENT_ID: requiredOn(
    'android',
    'EXPO_PUBLIC_GOOGLE_ANDROID_CLIENT_ID',
    process.env.EXPO_PUBLIC_GOOGLE_ANDROID_CLIENT_ID,
  ),
  GOOGLE_IOS_CLIENT_ID: requiredOn(
    'ios',
    'EXPO_PUBLIC_GOOGLE_IOS_CLIENT_ID',
    process.env.EXPO_PUBLIC_GOOGLE_IOS_CLIENT_ID,
  ),
  GOOGLE_WEB_CLIENT_ID: required(
    'EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID',
    process.env.EXPO_PUBLIC_GOOGLE_WEB_CLIENT_ID,
  ),

  // Verification anti-robot. Facultative : quand elle est eteinte, l'ecran de
  // connexion ne presente pas le widget.
  TURNSTILE_ENABLED: process.env.EXPO_PUBLIC_TURNSTILE_ENABLED === 'true',
  TURNSTILE_SITE_KEY: process.env.EXPO_PUBLIC_TURNSTILE_SITE_KEY?.trim() || undefined,
  TURNSTILE_CHALLENGE_URL:
    process.env.EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL?.trim() || 'https://yeyamo.com/turnstile',

  /**
   * Les operateurs Mobile Money ouverts, par pays, en JSON.
   *
   * <p>Lue par `src/features/payments/cash-in.ts`. Absente, aucun operateur
   * n'est propose et le formulaire de paiement se declare indisponible pour le
   * pays — c'est le comportement voulu tant qu'aucun agregateur n'a confirme sa
   * capacite. Elle n'est donc **pas** obligatoire, meme en production.</p>
   */
  CASH_IN_OPERATOR_CONFIG: process.env.EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG?.trim() || undefined,

  /**
   * Les paiements sont-ils ouverts ? (R2 lot B)
   *
   * <p><strong>Faux par defaut, et faux en V1.</strong> L'agregateur HR-Skills
   * Pay n'est pas utilisable ; les paiements reviennent en V1.1 avec un autre
   * agregateur.</p>
   *
   * <p>Ce drapeau <strong>masque</strong>, il ne supprime rien. Aucun ecran
   * n'est retire, aucun code de paiement n'est efface : les cinq endroits qui
   * presentaient `MobileMoneyForm` offrent le parcours sans paiement, et les
   * routes serveur correspondantes <strong>refusent</strong> de leur cote
   * (`@RequiresPayments`, 409 `PAYMENTS_DISABLED`). Les deux barrieres sont
   * independantes : le mobile peut mentir, le serveur non.</p>
   *
   * <p>Ce que la V1 fait a la place :</p>
   * <ul>
   *   <li>offres (`ACTIVITY`, `TABLE`) : reservation <strong>sans
   *       acompte</strong>. Le client reserve, recoit son QR `YYB1.`, le
   *       partenaire le scanne. Delai d'annulation et tolerance de retard
   *       s'appliquent toujours.</li>
   *   <li>billets : <strong>gratuits uniquement</strong>, avec le plafond
   *       existant de 10 par compte et par evenement.</li>
   *   <li>commandes d'oeuvres : indisponibles, avec la raison affichee.</li>
   * </ul>
   *
   * <p>Faux par defaut et non vrai : un oubli de variable ferme le paiement
   * plutot que de l'ouvrir. C'est le sens correct de l'erreur — un parcours
   * manquant se voit, un paiement qu'on ne peut pas encaisser ne se voit
   * qu'apres.</p>
   */
  PAYMENTS_ENABLED: process.env.EXPO_PUBLIC_PAYMENTS_ENABLED === 'true',

  // Developpement seulement. Hors `development`, la valeur est forcee a faux
  // quelle que soit la variable : un build de sortie ne doit pas pouvoir
  // effacer la session au demarrage sur la foi d'une variable mal posee.
  DEV_FORCE_CLEAN_SESSION:
    APP_ENV === 'development' && process.env.EXPO_PUBLIC_DEV_FORCE_CLEAN_SESSION === 'true',
};

/**
 * Le mode demonstration est-il autorise ?
 *
 * <p><strong>Le seul predicat</strong> qui en decide. Tous les points d'entree
 * le consultent : le bouton de l'ecran de connexion, `authService.loginDemo`,
 * et la restauration d'une session de demonstration au demarrage.</p>
 *
 * <p>Les gardes precedentes testaient `APP_ENV === 'production'`, ce qui
 * laissait **`preview` ouvert** : un APK de preview affichait les boutons de
 * demonstration, acceptait `loginDemo`, et restaurait une session de
 * demonstration enregistree. Or un APK de preview circule — c'est son role.</p>
 *
 * <p>Ancre sur `APP_ENV` et non sur `__DEV__`, parce qu'un build EAS de profil
 * `development` a `__DEV__` a faux tout en etant bien un environnement de
 * developpement : la demonstration doit y rester disponible.</p>
 */
export function isDemoAllowed(): boolean {
  return APP_ENV === 'development';
}

// ---- La validation au demarrage -------------------------------------------

/**
 * Turnstile active sans sa configuration = connexion impossible.
 *
 * <p>Ce n'est pas une degradation, c'est un verrouillage : sans cle de site,
 * `TurnstileWidget` affiche un avertissement et ne produit **aucun jeton**
 * (`TurnstileWidget.tsx:34-36`), et l'ecran de connexion refuse de soumettre
 * tant qu'il n'en a pas (`login.tsx`). Personne ne peut plus entrer.</p>
 *
 * <p>L'adresse du challenge compte autant : `TurnstileChallenge` construit
 * l'adresse a partir de cette variable, suivie de `?action=...`, et n'accepte
 * que les hotes `yeyamo.com` et `challenges.cloudflare.com`. Une adresse
 * absente retombe sur la valeur par
 * defaut, qui doit donc exister reellement.</p>
 */
if (ENV.TURNSTILE_ENABLED) {
  if (!ENV.TURNSTILE_SITE_KEY) {
    problems.push('EXPO_PUBLIC_TURNSTILE_SITE_KEY est obligatoire quand EXPO_PUBLIC_TURNSTILE_ENABLED vaut true');
  }
  if (!process.env.EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL?.trim()) {
    problems.push(
      'EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL est obligatoire quand EXPO_PUBLIC_TURNSTILE_ENABLED vaut true '
      + '(forme attendue : https://yeyamo.com/turnstile)',
    );
  } else if (!/^https:\/\/[^/]+\//.test(ENV.TURNSTILE_CHALLENGE_URL)) {
    problems.push('EXPO_PUBLIC_TURNSTILE_CHALLENGE_URL doit etre une adresse https complete');
  }
}

/**
 * Ce que la validation a trouve, pour l'ecran d'erreur generique.
 *
 * <p>En `production` on ne montre pas la liste : elle nomme des variables
 * d'infrastructure. `src/app/_layout.tsx` affiche l'ecran d'erreur habituel, et
 * c'est la trace de developpement qui porte le detail.</p>
 */
export const ENV_PROBLEMS: readonly string[] = problems;

if (problems.length > 0) {
  const detail = problems.map((line) => `  - ${line}`).join('\n');
  if (__DEV__) {
    // Message complet, uniquement dans la console de developpement.
    console.error(`[YEYAMO_ENV] Configuration incomplete (${APP_ENV}) :\n${detail}`);
  }
  if (IS_RELEASE) {
    // Un build de sortie mal configure ne doit pas demarrer : il parlerait a la
    // mauvaise adresse, ou afficherait une carte noire. Le message reste
    // generique, l'ErrorBoundary de `_layout.tsx` le presente.
    throw new Error(
      __DEV__
        ? `Configuration d'environnement incomplete :\n${detail}`
        : "L'application n'est pas configuree correctement. Contactez l'assistance.",
    );
  }
}

export default ENV;
