/**
 * T2-A 4.1 et 4.2 — l'onglet « Créer » qui tourne, et celui qui est vide.
 *
 * <p>Constat de Daryl : un partenaire NON vérifié voit un chargement infini et
 * aucun menu ; un ANCIEN explorateur voit un onglet vide et
 * « La publication n'est pas activée pour votre pays ».</p>
 *
 * <p>Causes lues dans le code, puis confirmées en production :</p>
 * <ol>
 *   <li>La garde de création attend `GET /partners/me`, qui hérite du délai
 *       général de 15 s et des deux reprises de react-query : près de cinquante
 *       secondes d'attente possible, y compris pour une réponse connue d'avance
 *       (404 « aucun dossier », 403 « rôle absent du jeton »).</li>
 *   <li>`isPartner` vient du magasin d'authentification, qui s'hydrate après le
 *       premier rendu : la garde passait de « autorisé » à « en chargement », et
 *       le layout remplaçait son navigateur — détruisant les écrans empilés.</li>
 *   <li>Le profil d'auth 4 porte `BJ` quand son compte porte `CM`. La
 *       configuration du Bénin n'ouvre pas la publication, donc toutes les
 *       options disparaissaient derrière un message qui ne nommait ni le pays ni
 *       le moyen d'en changer.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_create_tab_access.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');
const { emploieLaPhrase, pourquoi, valeur, FR, EN } = require('./_i18n_phrase');

const { scenario, runAll } = createRunner();

function read(relative) {
  // Fins de ligne normalisées : ces fichiers mêlent LF et CRLF selon l'outil qui
  // les a écrits, et une recherche multi-lignes s'y casserait.
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
function code(relative) {
  return strip(read(relative));
}
function serverCode(relative) {
  return strip(fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n'));
}

// ---------------------------------------------------------------------------
// 4.1 — la garde conclut, et vite
// ---------------------------------------------------------------------------

scenario('La lecture du dossier est bornée dans le temps', (check) => {
  const api = code('src/features/partner-dashboard/partner.api.ts');
  check('un délai court et explicite', /apiGet<PartnerProfile>\('\/partners\/me', \{ timeout: 3_000 \}\)/.test(api));

  const hooks = code('src/features/partner-dashboard/usePartnerDashboard.ts');
  check('aucune reprise sur une réponse terminale',
    /status === 403 \|\| status === 404/.test(hooks));
  check('au plus une reprise', /failureCount < 1/.test(hooks));
  check('un remontage ne relance pas la lecture', /staleTime: 60_000/.test(hooks));
});

scenario('Un navigateur déjà monté n\'est jamais remplacé par une attente', (check) => {
  for (const group of ['(create)', '(partner)']) {
    const layout = code(`src/app/${group}/_layout.tsx`);
    check(`${group} : l'accès accordé est mémorisé`, /everAllowed\.current = true;/.test(layout));
    check(`${group} : l'attente ne s'applique qu'avant`,
      /creation\.isLoading && !everAllowed\.current/.test(layout));
    check(`${group} : un refus réel ferme toujours la porte`,
      /!creation\.canCreate && !creation\.isLoading/.test(layout));
  }
});

scenario('L\'écran d\'attente dit ce que la validation ouvrira', (check) => {
  const screen = read('src/components/partner-dashboard/PartnerStatusScreen.tsx');
  check('le texte attendu est là',
    /Votre compte partenaire est en attente de validation\. La publication de lieux, d'événements, d'offres et d'œuvres sera disponible après vérification\./.test(screen));
  check('le statut du dossier est affiché', /Dossier en cours de validation\$\{access\.status/.test(screen));
  check('la date d\'envoi aussi', /Dossier envoyé le \$\{sentOn\}/.test(screen));
  check('« Actualiser » reste offert', /label: 'Actualiser'/.test(screen));
});

// ---------------------------------------------------------------------------
// 4.2 — le pays
// ---------------------------------------------------------------------------

scenario('L\'onglet Créer nomme le pays et mène au réglage', (check) => {
  const choice = code('src/app/(create)/choice.tsx');
  check('le pays est nommé',
    /Votre compte est réglé sur \$\{countryName\}\. La publication n'y est pas encore ouverte\./.test(choice)
      || /Votre compte est réglé sur \$\{countryName\}\. La publication n’y est pas encore ouverte\./.test(choice));
  check('un compte sans pays a son propre message',
    /Votre compte n’a pas encore de pays/.test(choice));
  check('le réglage est à un geste', /label="Modifier mon pays"/.test(choice));
  check('il mène au bon écran', /router\.push\('\/\(explore\)\/preferences'\)/.test(choice));
  check('l\'ancien message sans issue a disparu',
    !/La publication n’est pas activée pour votre pays\./.test(choice));
});

scenario('Changer le pays du compte est devenu explicite', (check) => {
  const preferences = code('src/app/(explore)/preferences.tsx');
  /*
   * T2b : les deux phrases vivent dans les dictionnaires. La garantie tient à ce
   * que l'écran POSE la question et DISE ce qu'elle emporte, dans les deux
   * langues -- pas à la tournure française exacte. La seconde clé porte encore
   * la ville à rechoisir : c'est le fond de l'avertissement, et il est vérifié
   * dans le dictionnaire lui-même.
   */
  check('une confirmation est demandée',
    emploieLaPhrase(preferences, 'explore.preferences.changeCountryLabel'),
    pourquoi(preferences, 'explore.preferences.changeCountryLabel'));
  check('ce que le changement emporte est dit',
    emploieLaPhrase(preferences, 'explore.preferences.countryChangeWarning')
    && /votre ville sera à choisir de nouveau/.test(valeur(FR, 'explore.preferences.countryChangeWarning'))
    && /pick your city again/i.test(valeur(EN, 'explore.preferences.countryChangeWarning')),
    pourquoi(preferences, 'explore.preferences.countryChangeWarning'));
  check('annuler n\'écrit rien', /if \(!confirmed\) return;/.test(preferences));
});

scenario('Aucun chemin implicite n\'écrit le pays du compte', (check) => {
  // Les SEULS appels qui écrivent `country_code` sur un profil.
  const writers = ['src/app/(explore)/preferences.tsx', 'src/app/(profile)/edit-profile.tsx'];
  const all = fs.readdirSync(path.join(PROJECT_ROOT, 'src', 'app'), { recursive: true })
    .filter((entry) => typeof entry === 'string' && entry.endsWith('.tsx'))
    .map((entry) => `src/app/${String(entry).split(path.sep).join('/')}`);
  const unexpected = all.filter((file) => {
    if (writers.includes(file)) return false;
    return /useSelectCountry|useUpdateCountryLocation|useUpdateProfileLocation/.test(code(file));
  });
  check('aucun autre écran ne change le pays', unexpected.length === 0, unexpected.join(', '));
  check('l\'aventure garde son pays en local',
    !/useSelectCountry|useUpdateCountryLocation/.test(code('src/app/(explore)/adventure.tsx')));
});

scenario('Le pays du compte suit celui du profil, et jamais l\'inverse', (check) => {
  const sync = serverCode('auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/event/UserCountrySyncConsumer.java');
  check('le consommateur existe', /class UserCountrySyncConsumer/.test(sync));
  check('il suit les deux noms de l\'événement',
    /profile\.location_updated/.test(sync) && /UserLocationUpdated/.test(sync));
  check('il n\'efface jamais', /countryCode != null && !countryCode\.equals\(user\.getCountryCode\(\)\)/.test(sync));
  check('il a son propre groupe de consommateurs', /-country-sync/.test(sync));

  const profile = serverCode('user-service/src/main/java/com/yeyamo_mobile/api/user_service/domain/model/UserProfile.java');
  check('le profil ne remplit que ce qui est vide à la création',
    /if \(countryCode != null\) this\.countryCode = countryCode;/.test(profile));
});

runAll();
