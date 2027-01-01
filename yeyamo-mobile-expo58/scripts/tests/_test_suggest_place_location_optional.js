/**
 * G2.2 (R23) — suggérer un lieu n'exige plus de position.
 *
 * <p><strong>Le défaut.</strong>
 * `(create)/suggest-place-step2.tsx` exigeait `coordinates` pour avancer, et le
 * message disait « touchez la carte pour positionner le lieu ». Sans un geste
 * sur la carte, on ne pouvait PAS passer à l'étape suivante. Or une suggestion
 * de lieu vient souvent de quelqu'un qui n'est pas sur place, et refuser la
 * permission de localisation enfermait le formulaire — il n'y avait aucune
 * sortie.</p>
 *
 * <p><strong>La correction, et ce qu'elle reprend.</strong> La position devient
 * facultative, comme à la création d'un événement, et le même choix est offert :
 * « utiliser ma position », ou la carte, ou rien. Un refus de permission affiche
 * la raison rendue par `useLocation` — autorisation refusée, réglages à ouvrir,
 * position indisponible — et dit explicitement qu'on peut continuer sans.</p>
 *
 * <p><strong>L'arborescence région puis arrondissement n'est pas touchée</strong>,
 * comme la consigne le demande : un scénario le vérifie, pour qu'une correction
 * de la position ne l'emporte pas au passage.</p>
 *
 * Exécution :  node scripts/tests/_test_suggest_place_location_optional.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('SuggestPlaceLocationOptionalPermissionTest');

function read(relative) {
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')).replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));

const STEP = 'src/app/(create)/suggest-place-step2.tsx';

scenario('La position n’est plus exigée pour avancer', (check) => {
  const screen = code(STEP);
  /*
   * LA regle de ce test : `coordinates` ne doit plus figurer dans la condition
   * qui bloque. C'etait `if (!countryCode || !address.trim() || !coordinates)`.
   */
  check('la condition de blocage ne regarde plus la position',
    /if \(!countryCode \|\| !address\.trim\(\)\) \{/.test(screen),
    'la position est encore exigee');
  check('le pays et l’adresse restent exigés, eux',
    /!countryCode \|\| !address\.trim\(\)/.test(screen));
  check('le message n’ordonne plus de toucher la carte',
    !/touchez la carte pour positionner le lieu/.test(screen));
  check('et il nomme ce qui reste obligatoire',
    /Choisissez un pays et renseignez l’adresse du lieu/.test(screen));
});

scenario('La position absente part bien comme absente', (check) => {
  const screen = code(STEP);
  check('la charge utile accepte l’absence',
    /coordinates: coordinates \?\? undefined/.test(screen),
    'le magasin attend undefined, pas null');
  // La bannière de la carte doit le dire, sans quoi la personne cherche.
  check('la carte annonce que la position est facultative',
    /Position facultative/.test(screen));
});

scenario('Le même choix qu’à la création d’un événement est offert', (check) => {
  const screen = code(STEP);
  check('le crochet de position est utilisé', /const location = useLocation\(\);/.test(screen));
  check('un bouton prend la position', /takeCurrentPosition/.test(screen));
  check('il est nommé comme ailleurs dans l’application',
    /Utiliser ma position/.test(screen));
  check('il porte son libellé d’accessibilité',
    /accessibilityLabel="Utiliser ma position actuelle"/.test(screen));

  /*
   * Le MEME crochet que `AddressPicker`, celui du parcours evenement : une regle
   * recopiee est une regle qui diverge.
   */
  const picker = code('src/components/location/AddressPicker.tsx');
  check('AddressPicker utilise le même crochet', /useLocation\(\)/.test(picker));
  check('et le même appel', /location\.requestLocation\(\)/.test(picker)
    && /location\.requestLocation\(\)/.test(screen));
});

scenario('Un refus de permission n’enferme pas le formulaire', (check) => {
  const screen = code(STEP);
  check('la raison du refus est affichée', /location\.error \?/.test(screen));
  check('les réglages sont proposés quand c’est le seul recours',
    /location\.settingsRequired \?/.test(screen) && /location\.openSettings/.test(screen));
  /*
   * C'est LA phrase qui manquait : sans elle, la personne qui vient de refuser
   * la permission ne sait pas qu'elle peut quand meme continuer.
   */
  check('et il est dit qu’on peut continuer sans position',
    /Vous pouvez continuer sans position/.test(screen));
  // Le refus ne leve pas : le crochet rend `null`, et l'ecran n'en fait rien.
  check('aucune exception n’est levée sur un refus',
    /const current = await location\.requestLocation\(\);\s*\n\s*if \(current\)/.test(screen));
});

scenario('L’arborescence région puis arrondissement reste telle quelle', (check) => {
  const screen = code(STEP);
  check('les champs administratifs sont toujours là',
    /AdministrativeAreaFields/.test(screen));
  check('la région précise le lieu', /area\.regionName/.test(screen));
  check('et l’arrondissement la précise encore', /area\.districtName/.test(screen));
  // La consigne le demande explicitement : elle ne devait pas bouger.
  check('l’identifiant de zone administrative part toujours',
    /administrative_area_id: area\.administrativeAreaId/.test(screen));
});

scenario('La carte reste un chemin possible, elle n’est pas retirée', (check) => {
  const screen = code(STEP);
  check('la carte est toujours rendue', /<NativeMap/.test(screen));
  check('un appui y pose encore le repère',
    /onPress=\{\(event: \{ nativeEvent: \{ coordinate: Coordinates \} \} \) =>|setCoordinates\(event\.nativeEvent\.coordinate\)/
      .test(screen));
  check('et le repère reste déplaçable', /draggable/.test(screen));
});

runAll();
