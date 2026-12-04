import app from './app.json';
import type { ConfigContext, ExpoConfig } from 'expo/config';

// JSON imports widen literal values (for example, "portrait" becomes string).
// The file is the canonical Expo config, so retain Expo's configuration type here.
const base = app.expo as unknown as ExpoConfig;

/**
 * La configuration Expo, en fonction de l'environnement.
 *
 * <p>`app.json` porte tout ce qui ne depend pas de l'environnement. Ce fichier
 * n'ajoute que ce qui en depend : les identifiants, le trafic en clair, la cle
 * Google Maps Android et les mises a jour a distance.</p>
 *
 * <p>**Aucune valeur sensible ici** : seuls des noms de variables. Les valeurs
 * arrivent par les variables EAS au moment du build.</p>
 */

type AppEnvironment = 'development' | 'preview' | 'production';

function readEnvironment(): AppEnvironment {
  const raw = process.env.EXPO_PUBLIC_APP_ENV ?? process.env.APP_ENV ?? 'development';
  if (raw === 'production') return 'production';
  // `staging` est l'ancien nom de `preview` : un profil encore configure avec
  // cette valeur ne doit pas retomber en `development`, ce qui reautoriserait
  // le trafic en clair.
  if (raw === 'preview' || raw === 'staging') return 'preview';
  return 'development';
}

const APP_ENV = readEnvironment();
const IS_RELEASE = APP_ENV !== 'development';

/**
 * Les identifiants natifs.
 *
 * <p>`com.yeyamo.mobile` existait deja dans `app.json` : il est conserve a
 * l'identique, parce qu'il est **definitif** des le premier envoi sur Google
 * Play. Seul le profil `development` recoit le suffixe `.dev`, pour que la
 * version de developpement et celle de production puissent cohabiter sur le
 * meme telephone.</p>
 */
const BUNDLE_SUFFIX = APP_ENV === 'development' ? '.dev' : '';
const ANDROID_PACKAGE = `${base.android?.package ?? 'com.yeyamo.mobile'}${BUNDLE_SUFFIX}`;
const IOS_BUNDLE_IDENTIFIER = `${base.ios?.bundleIdentifier ?? 'com.yeyamo.mobile'}${BUNDLE_SUFFIX}`;

const PROJECT_ID = base.extra?.eas?.projectId as string | undefined;

/**
 * Les API a motif requis d'Apple, et pourquoi cette application les touche.
 *
 * <p>Aucune n'est appelee directement par le code de l'application : elles le
 * sont par les modules Expo installes. Les declarer est neanmoins obligatoire,
 * l'App Store refuse l'envoi sinon.</p>
 */
const PRIVACY_ACCESSED_APIS = [
  {
    // expo-secure-store et le stockage de preferences de React Native ecrivent
    // dans UserDefaults.
    NSPrivacyAccessedAPIType: 'NSPrivacyAccessedAPICategoryUserDefaults',
    NSPrivacyAccessedAPITypeReasons: ['CA92.1'],
  },
  {
    // expo-image-picker et expo-image-manipulator lisent la date des fichiers
    // choisis pour en deriver un nom et un cache.
    NSPrivacyAccessedAPIType: 'NSPrivacyAccessedAPICategoryFileTimestamp',
    NSPrivacyAccessedAPITypeReasons: ['C617.1'],
  },
  {
    // L'envoi de medias verifie l'espace disponible avant d'ecrire un fichier
    // temporaire.
    NSPrivacyAccessedAPIType: 'NSPrivacyAccessedAPICategoryDiskSpace',
    NSPrivacyAccessedAPITypeReasons: ['E174.1'],
  },
  {
    // React Native mesure des durees a partir de l'heure de demarrage.
    NSPrivacyAccessedAPIType: 'NSPrivacyAccessedAPICategorySystemBootTime',
    NSPrivacyAccessedAPITypeReasons: ['35F9.1'],
  },
];

/**
 * Les donnees collectees, telles qu'elles seront declarees sur l'App Store.
 *
 * <p>`NSPrivacyTracking` est **faux** : l'application ne suit personne entre
 * applications, et ne declare donc aucun domaine de suivi ni
 * `NSUserTrackingUsageDescription`. Aucune donnee n'est liee a de la
 * publicite.</p>
 */
const PRIVACY_COLLECTED_DATA = [
  { type: 'NSPrivacyCollectedDataTypeEmailAddress', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypeName', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypePhoneNumber', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypePhotosorVideos', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypePreciseLocation', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypeCoarseLocation', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypeUserID', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  { type: 'NSPrivacyCollectedDataTypeOtherUserContent', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
  // Paiement Mobile Money (X7) : billets, reservations et oeuvres achetes.
  // Lie a l'identite, sans pistage -- aucune donnee d'achat ne sert a la
  // publicite.
  { type: 'NSPrivacyCollectedDataTypePurchaseHistory', linked: true, purposes: ['NSPrivacyCollectedDataTypePurposeAppFunctionality'] },
].map((entry) => ({
  NSPrivacyCollectedDataType: entry.type,
  NSPrivacyCollectedDataTypeLinked: entry.linked,
  NSPrivacyCollectedDataTypeTracking: false,
  NSPrivacyCollectedDataTypePurposes: entry.purposes,
}));

/**
 * Les reglages natifs qu'un build de sortie ne peut pas se permettre d'oublier.
 *
 * <p>Ces deux defauts ne se voient **pas** a la construction : l'un donne une carte grise
 * a l'ouverture de l'application, l'autre fait echouer Gradle avec un message qui ne
 * nomme pas la cause. Les attraper ici, pendant l'evaluation de la configuration, les
 * rend lisibles -- `eas build` s'arrete en citant la variable manquante.</p>
 *
 * <p>Rien n'est verifie en `development` : un build local n'a besoin ni de la cle Google
 * Maps (la carte y est acceptable en gris) ni de google-services.json.</p>
 */
function assertReleaseNativeConfig(googleServicesFile: string | undefined): void {
  if (!IS_RELEASE) return;

  const missing: string[] = [];

  // R2-011. Sans cette cle, react-native-maps affiche sur Android une carte GRISE,
  // sans message d'erreur ni trace. Le build reussit, l'application s'ouvre, et la
  // carte est simplement vide : rien ne dit qu'une variable manque.
  if (!process.env.EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY?.trim()) {
    missing.push(
      'EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY (sinon la carte Android est grise, sans erreur)',
    );
  }

  // R2-014. `google-services.json` est dans .gitignore -- c'est correct, il ne doit pas
  // etre commite. Mais un build EAS dans le nuage ne l'a donc PAS : il doit arriver par
  // la variable EAS de type `file` nommee GOOGLE_SERVICES_JSON. Sans elle, Gradle
  // echoue tard, sur un message qui parle de plugin Google et non de variable absente.
  if (!googleServicesFile) {
    missing.push(
      'GOOGLE_SERVICES_JSON (variable EAS de type `file` ; google-services.json est gitignore, '
        + 'donc absent du build dans le nuage)',
    );
  }

  if (missing.length > 0) {
    const lines = missing.map((item) => `  - ${item}`).join('\n');
    throw new Error(
      `Configuration native incomplete pour un build "${APP_ENV}" :\n${lines}\n`
        + 'Renseignez ces variables dans le profil EAS, puis relancez le build.',
    );
  }
}

export default ({ config }: ConfigContext): ExpoConfig => {
  const merged = { ...base, ...config };
  const android = { ...base.android, ...config.android } as NonNullable<ExpoConfig['android']> & {
    config?: Record<string, unknown>;
  };
  const ios = { ...base.ios, ...config.ios } as NonNullable<ExpoConfig['ios']> & {
    config?: Record<string, unknown>;
    privacyManifests?: Record<string, unknown>;
  };

  // R2-014. EAS pose le fichier dans un repertoire temporaire et met son CHEMIN dans la
  // variable. On le prefere donc au chemin relatif d'app.json, qui n'existe que sur le
  // poste de developpement.
  const googleServicesFile =
    process.env.GOOGLE_SERVICES_JSON?.trim() || android.googleServicesFile;
  assertReleaseNativeConfig(googleServicesFile);

  return {
    ...merged,

    // ---- Mises a jour a distance (expo-updates) --------------------------
    // La politique `appVersion` lie le paquet JavaScript a la version native :
    // une mise a jour n'atteint jamais un build dont le code natif differe.
    runtimeVersion: { policy: 'appVersion' },
    updates: PROJECT_ID
      ? { url: `https://u.expo.dev/${PROJECT_ID}`, fallbackToCacheTimeout: 0 }
      : undefined,

    plugins: [
      ...((base.plugins ?? []) as unknown as NonNullable<ExpoConfig['plugins']>),
      'expo-image',
      'expo-web-browser',
      // C3 M2.1. Le greffon de react-native-compressor. Il n'est pas optionnel :
      // `npx expo install` le reclame explicitement, et sans lui les sources
      // natives du module ne sont pas liees -- le build reussit et la compression
      // echoue a l'execution, ce qui est le pire des deux mondes.
      'react-native-compressor',
    ],

    /**
     * Trafic en clair : rien a declarer ici.
     *
     * <p>`android.usesCleartextTraffic` **n'existe pas** dans la configuration
     * Expo (`expo-doctor` le refuse comme propriete inconnue). Le declarer
     * demanderait le plugin `expo-build-properties`, que X6 n'autorise pas.</p>
     *
     * <p>Ce n'est pas un manque : avec `targetSdkVersion >= 28`, Android
     * refuse le trafic en clair **par defaut**. Un build de production ou de
     * preview est donc deja ferme, et c'est la configuration de securite
     * reseau que les builds de developpement d'Expo ajoutent qui autorise
     * l'adresse locale en http. La garde cote application reste
     * `src/config/env.ts`, qui refuse de demarrer si l'URL n'est pas en
     * `https://`.</p>
     */
    android: {
      ...android,
      package: ANDROID_PACKAGE,
      googleServicesFile,
      config: {
        ...(android.config ?? {}),
        googleMaps: {
          apiKey: process.env.EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY,
        },
      },
    },

    ios: {
      ...ios,
      bundleIdentifier: IOS_BUNDLE_IDENTIFIER,
      // **Aucune cle Google pour iOS** : la carte y est rendue par Apple Maps
      // (`src/components/maps/NativeMap.tsx` passe `provider: undefined`).
      // Declarer une cle sans configuration native donnerait une carte noire.
      config: { ...(ios.config ?? {}) },
      infoPlist: {
        ...(ios.infoPlist ?? {}),
        // Aucune exception ATS en sortie. En developpement, seule l'adresse
        // locale est autorisee, pas le trafic en clair en general.
        ...(IS_RELEASE
          ? {}
          : {
            NSAppTransportSecurity: {
              NSAllowsLocalNetworking: true,
              NSExceptionDomains: {
                localhost: { NSExceptionAllowsInsecureHTTPLoads: true },
              },
            },
          }),
      },
      privacyManifests: {
        NSPrivacyTracking: false,
        NSPrivacyTrackingDomains: [],
        NSPrivacyAccessedAPITypes: PRIVACY_ACCESSED_APIS,
        NSPrivacyCollectedDataTypes: PRIVACY_COLLECTED_DATA,
      },
    },

    extra: {
      ...(merged.extra ?? {}),
      appEnvironment: APP_ENV,
    },
  };
};
