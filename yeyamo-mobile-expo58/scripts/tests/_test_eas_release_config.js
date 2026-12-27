/**
 * P5 — Ce qu'un build EAS de sortie ne peut pas se permettre d'oublier.
 *
 * <p><strong>Les deux écarts trouvés le 27/12.</strong></p>
 *
 * <ol>
 *   <li>Le profil `preview` n'avait PAS `autoIncrement`. Avec
 *   `appVersionSource: "remote"`, EAS garde la version côté serveur mais ne
 *   l'incrémente que si on le lui demande : deux builds `preview` successifs
 *   partageaient donc le même `versionCode` et le même `buildNumber`, et Google
 *   Play refuse un envoi dont le `versionCode` existe déjà. L'échec arrive à
 *   l'envoi, après trente minutes de build.</li>
 *
 *   <li>`submit.production` était un objet VIDE. `eas submit` demandait alors la
 *   piste de façon interactive — ou envoyait sur la piste par défaut. Pour un
 *   test fermé, la piste est `internal`, et elle doit être écrite dans le
 *   fichier plutôt que retapée à chaque envoi.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_eas_release_config.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
const eas = JSON.parse(read('eas.json'));
const app = JSON.parse(read('app.json')).expo;
const appConfig = read('app.config.ts');

scenario('Les versions s\'incrémentent sur les deux profils de sortie', (check) => {
  check('la source de version est distante', eas.cli.appVersionSource === 'remote');
  check('production s\'incrémente', eas.build.production.autoIncrement === true);
  check('preview aussi — sinon Play refuse le second envoi', eas.build.preview.autoIncrement === true);
  check('development, lui, n\'a pas à s\'incrémenter', eas.build.development.autoIncrement === undefined);
});

scenario('L\'identifiant du paquet est définitif sur les profils de sortie', (check) => {
  check('Android et iOS portent le même identifiant',
    app.android.package === 'com.yeyamo.mobile' && app.ios.bundleIdentifier === 'com.yeyamo.mobile');
  check('seul le développement reçoit un suffixe',
    /const BUNDLE_SUFFIX = APP_ENV === 'development' \? '\.dev' : '';/.test(appConfig));
  check('preview et production ne sont donc pas suffixés',
    /const IS_RELEASE = APP_ENV !== 'development';/.test(appConfig));
});

scenario('L\'envoi vise la piste de test interne', (check) => {
  check('production déclare sa piste', eas.submit.production.android.track === 'internal');
  check('preview aussi', eas.submit.preview.android.track === 'internal');
  check('aucune clé de compte de service dans le fichier',
    !/serviceAccountKeyPath|"key"|credential/i.test(read('eas.json')));
});

scenario('Aucune URL locale ne peut atteindre un build de sortie', (check) => {
  const env = read('src/config/env.ts');
  check('une URL de sortie doit être en https', /url\.protocol !== protocol/.test(env));
  check('et viser l\'hôte de production', /url\.hostname !== PRODUCTION_API_HOST/.test(env));
  check('l\'hôte est écrit une seule fois', /const PRODUCTION_API_HOST = 'api\.yeyamo\.com';/.test(env));
  check('l\'adresse locale n\'existe qu\'en développement',
    /const IS_RELEASE = APP_ENV !== 'development';/.test(env));
  check('aucune exception ATS en sortie côté iOS',
    /\.\.\.\(IS_RELEASE\n\s+\? \{\}/.test(appConfig));

  check('aucune URL en clair dans eas.json', !/http:\/\//.test(read('eas.json')));
  check('aucune URL en clair dans app.json', !/http:\/\//.test(read('app.json')));
});

scenario('Chaque permission porte sa phrase d\'usage', (check) => {
  const plist = app.ios.infoPlist;
  [
    ['NSLocationWhenInUseUsageDescription', 'localisation'],
    ['NSCameraUsageDescription', 'caméra'],
    ['NSMicrophoneUsageDescription', 'micro'],
    ['NSPhotoLibraryUsageDescription', 'photos'],
  ].forEach(([key, what]) => {
    check(`iOS déclare la phrase pour ${what}`, typeof plist[key] === 'string' && plist[key].length > 20);
    check(`la phrase de ${what} dit à quoi elle sert`, /YeYamo/.test(plist[key]));
  });

  const permissions = app.android.permissions ?? [];
  ['ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION', 'CAMERA', 'RECORD_AUDIO', 'POST_NOTIFICATIONS']
    .forEach((permission) => {
      check(`Android déclare ${permission}`, permissions.includes(`android.permission.${permission}`));
    });

  // Les greffons portent la même phrase : deux textes différents pour la même
  // demande donneraient deux libellés selon l'écran qui l'ouvre.
  const pickerPlugin = (app.plugins ?? []).find((entry) => Array.isArray(entry) && entry[0] === 'expo-image-picker');
  check('le sélecteur de médias porte ses deux phrases',
    Boolean(pickerPlugin) && typeof pickerPlugin[1].photosPermission === 'string'
      && typeof pickerPlugin[1].cameraPermission === 'string');
  const locationPlugin = (app.plugins ?? []).find((entry) => Array.isArray(entry) && entry[0] === 'expo-location');
  check('la localisation n\'est jamais demandée en arrière-plan',
    Boolean(locationPlugin) && locationPlugin[1].isIosBackgroundLocationEnabled === false
      && locationPlugin[1].isAndroidBackgroundLocationEnabled === false);
});

scenario('Les variables publiques attendues sont nommées, jamais leurs valeurs', (check) => {
  const easText = read('eas.json');
  check('seul le nom de l\'environnement est écrit dans eas.json',
    /"EXPO_PUBLIC_APP_ENV": "preview"/.test(easText) && /"EXPO_PUBLIC_APP_ENV": "production"/.test(easText));
  check('aucune clé d\'API dans eas.json', !/AIza|sk_live|-----BEGIN/.test(easText));
  check('aucune clé d\'API dans app.json', !/AIza|sk_live|-----BEGIN/.test(read('app.json')));

  // Les deux variables sans lesquelles un build de sortie échoue tard, et mal.
  check('la clé Google Maps Android est exigée à la configuration',
    /EXPO_PUBLIC_GOOGLE_MAPS_ANDROID_API_KEY\?\.trim\(\)/.test(appConfig));
  check('google-services.json est attendu comme variable de type fichier',
    /process\.env\.GOOGLE_SERVICES_JSON\?\.trim\(\)/.test(appConfig));
  check('l\'absence est signalée en nommant la variable',
    /Configuration native incomplete pour un build/.test(appConfig));
});

scenario('expo-dev-client reste une dépendance de production', (check) => {
  const manifest = JSON.parse(read('package.json'));
  check('le paquet est dans dependencies', Boolean(manifest.dependencies['expo-dev-client']));
  check('et pas dans devDependencies', !manifest.devDependencies?.['expo-dev-client']);
  check('à sa version d\'origine', manifest.dependencies['expo-dev-client'] === '~58.0.21');
});

runAll();
