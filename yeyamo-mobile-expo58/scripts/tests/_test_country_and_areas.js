/**
 * F4 — PAYS ET ARRONDISSEMENTS (P8).
 *
 * <p><strong>F4.1, le constat.</strong> Partout où l'on choisit un pays, la liste
 * proposait tout ce que le serveur rendait. V1 n'ouvre que le Cameroun : chaque
 * autre entrée est une impasse, et le pays unique devait être présélectionné au
 * lieu d'être à choisir.</p>
 *
 * <p><strong>F4.2, le constat.</strong> Les zones administratives, les villes et
 * les localités se parcourent à la main. Le Cameroun compte dix régions et des
 * centaines d'arrondissements, et l'écran de suggestion les mêlait dans UNE
 * liste à plat, sans champ de recherche : atteindre « Yaoundé 1 » demandait de
 * faire défiler la liste entière.</p>
 *
 * Exécution :  node scripts/tests/_test_country_and_areas.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/*
 * Les commentaires sont retirés AVANT toute recherche : ils citent ce qui a été
 * remplacé, et une explication ne doit pas faire échouer sa propre
 * vérification. L'ancrage en début de ligne distingue un commentaire d'une
 * chaîne de caractères qui contiendrait les mêmes deux signes.
 */
function strip(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));

const open = require(PROJECT_ROOT + '/src/features/country/open-countries.ts');
const search = require(PROJECT_ROOT + '/src/features/country/area-search.ts');

// ───────────────────────────────────────────────────────────── F4.1

scenario('F4.1 : V1 n’ouvre que le Cameroun, par une seule configuration', (check) => {
  check('un seul pays ouvert', open.OPEN_COUNTRY_CODES.length === 1,
    open.OPEN_COUNTRY_CODES.join(', '));
  check('et c’est le Cameroun', open.OPEN_COUNTRY_CODES[0] === 'CM');
  check('le pays par défaut en découle', open.DEFAULT_COUNTRY_CODE === 'CM');

  check('CM est reconnu', open.isOpenCountry('CM') === true);
  check('la casse n’a pas d’importance', open.isOpenCountry('cm') === true);
  check('les espaces non plus', open.isOpenCountry(' Cm ') === true);
  check('un autre pays est fermé', open.isOpenCountry('SN') === false);
  check('un code absent est fermé', open.isOpenCountry(null) === false);
});

scenario('F4.1 : la liste est réduite, jamais inventée', (check) => {
  const serveur = [
    { code: 'CM', name: 'Cameroun' },
    { code: 'SN', name: 'Sénégal' },
    { code: 'CI', name: 'Côte d’Ivoire' },
  ];
  const reduite = open.openCountriesOnly(serveur);
  check('un seul pays reste', reduite.length === 1, String(reduite.length));
  check('c’est le Cameroun', reduite[0].code === 'CM');
  // Le filtre ne FABRIQUE jamais un pays : si le serveur n'a rien rendu, la
  // liste reste vide, et l'ecran affiche son erreur au lieu d'un faux choix.
  check('une liste vide reste vide', open.openCountriesOnly([]).length === 0);
  check('un serveur sans le Cameroun ne le fabrique pas',
    open.openCountriesOnly([{ code: 'SN', name: 'Sénégal' }]).length === 0);
});

scenario('F4.1 : le Cameroun est présélectionné', (check) => {
  const serveur = [{ code: 'SN' }, { code: 'CM' }];
  check('sans choix préalable, le Cameroun est pris',
    open.preselectedCountryCode(serveur, null) === 'CM');
  check('un choix déjà ouvert est conservé',
    open.preselectedCountryCode(serveur, 'cm') === 'CM');
  // Un pays ferme choisi autrefois -- un compte cree avant F4.1 -- est ramene
  // sur le pays ouvert : l'ecran ne reste pas sur une impasse.
  check('un choix fermé est ramené sur le pays ouvert',
    open.preselectedCountryCode(serveur, 'SN') === 'CM');
  check('sans pays rendu par le serveur, rien n’est présélectionné',
    open.preselectedCountryCode([], null) === null);
});

scenario('F4.1 : le filtre est posé à la source, pas écran par écran', (check) => {
  const hooks = code('src/features/country/country.hooks.ts');
  check('la liste complète passe par le filtre',
    /queryFn: async \(\) => openCountriesOnly\(\(await countryApi\.countries\(\)\)/.test(hooks));
  check('la liste des pays disponibles aussi',
    /return openCountriesOnly\(\(await countryApi\.available\(\)\)/.test(hooks));
  check('et son repli hérité également',
    /return openCountriesOnly\(\(await countryApi\.countries\(\)\)\n\s*\.map\(mapCountrySummary\)/.test(hooks));

  // Rien n'est supprime : la requete part entiere, le serveur rend tout, et
  // rouvrir un pays ne demande qu'une entree de plus dans la liste.
  check('la requête du serveur n’est pas amputée',
    hooks.includes('countryApi.countries()') && hooks.includes('countryApi.available()'));

  /*
   * Les deux derniers endroits ou un pays FERME pouvait entrer : un champ de
   * deux lettres saisi a la main, chez le partenaire. Le champ reste, mais il
   * n'est modifiable que si plus d'un pays est ouvert.
   */
  for (const chemin of ['src/app/(auth)/register-partner.tsx',
    'src/app/(partner-dashboard)/dossier.tsx']) {
    const ecran = code(chemin);
    check(`${chemin} : le code pays ne se saisit plus à la main`,
      /OPEN_COUNTRY_CODES\.length > 1\n?\s*\? <Input label="Code pays"/.test(ecran));
    /*
     * F4 a : c'est le NOM qui s'affiche, jamais le code brut.
     *
     * T1 : la regle epinglait le libelle francais litteral `label="Pays"`, qui
     * est traduit sur l'ecran d'inscription partenaire depuis cette phase. Ce
     * que F4.1 garantit n'est PAS la forme du libelle, c'est que le champ est
     * en LECTURE SEULE et nourri par `countryName` : la regle accepte donc les
     * deux formes du libelle, et ne perd rien de sa portee.
     *
     * <p>Que le libelle soit traduit est une exigence du lot T, et son garde
     * est `_test_no_hardcoded_ui_strings.js`, qui arrive en T2 et couvrira
     * `dossier.tsx` en T3a. Le poser ici l'aurait exige d'un ecran que T1 ne
     * traduit pas encore.</p>
     */
    check(`${chemin} : le nom du pays s’affiche, en lecture seule`,
      /: <Input label=(?:"Pays"|\{t\('[a-zA-Z.]+'\)\}) value=\{countryName \?\? ''\} editable=\{false\}/.test(ecran));
    check(`${chemin} : le nom vient du serveur, pas d’une table locale`,
      /useCountryName\(countryCode\)/.test(ecran));
    check(`${chemin} : le code part au serveur, inchangé`,
      !/useState\('CM'\)/.test(ecran) && /useState\(DEFAULT_COUNTRY_CODE\)/.test(ecran));
  }

  const register = code('src/app/(auth)/register.tsx');
  check('l’inscription présélectionne par la règle partagée',
    /preselectedCountryCode\(countries\.data, selectedCountryCode\)/.test(register));
  check('et ne recouvre pas un choix déjà fait',
    /if \(selectedCountryCode \|\| !countries\.data\?\.length\) return;/.test(register));
});

// ───────────────────────────────────────────────────────────── F4.2

scenario('AdministrativeAreaSearchIgnoresAccentsTest', (check) => {
  // Le cas du cahier, mot pour mot.
  check('« yaounde » trouve « Yaoundé 1 »', search.matchesSearch('Yaoundé 1', 'yaounde') === true);
  check('« YAOUNDE » aussi', search.matchesSearch('Yaoundé 1', 'YAOUNDE') === true);
  check('« Yaoundé » aussi, avec son accent', search.matchesSearch('Yaoundé 1', 'Yaoundé') === true);
  check('« yaounde 1 » aussi', search.matchesSearch('Yaoundé 1', 'yaounde 1') === true);

  check('« douala » trouve « Douala »', search.matchesSearch('Douala', 'douala') === true);
  check('« ngaoundere » trouve « Ngaoundéré »',
    search.matchesSearch('Ngaoundéré', 'ngaoundere') === true);
  check('« extreme » trouve « Extrême-Nord »',
    search.matchesSearch('Extrême-Nord', 'extreme') === true);
  // Le trait d'union et l'apostrophe valent un espace, dans les deux sens.
  check('« extreme nord » trouve « Extrême-Nord »',
    search.matchesSearch('Extrême-Nord', 'extreme nord') === true);
  check('« nkol-eton » trouve « Nkol Eton »',
    search.matchesSearch('Nkol Eton', 'nkol-eton') === true);

  check('une recherche vide ne filtre rien', search.matchesSearch('Yaoundé 1', '') === true);
  check('un espace seul non plus', search.matchesSearch('Yaoundé 1', '   ') === true);
  check('ce qui ne correspond pas est écarté',
    search.matchesSearch('Yaoundé 1', 'garoua') === false);

  check('la normalisation retire accents et casse',
    search.normalizeForSearch('Yaoundé 1') === 'yaounde 1',
    search.normalizeForSearch('Yaoundé 1'));
  check('et resserre les espaces',
    search.normalizeForSearch('  Extrême   -  Nord  ') === 'extreme nord',
    search.normalizeForSearch('  Extrême   -  Nord  '));
  check('un texte absent rend une chaîne vide', search.normalizeForSearch(null) === '');
});

scenario('F4.2 : la liste filtrée garde son ordre', (check) => {
  const options = [
    { label: 'Adamaoua', value: '1' },
    { label: 'Centre', value: '2' },
    { label: 'Est', value: '3' },
    { label: 'Extrême-Nord', value: '4' },
  ];
  const filtered = search.filterByLabel(options, 'e');
  check('l’ordre d’origine est conservé',
    filtered.map((item) => item.value).join(',') === '2,3,4',
    filtered.map((item) => item.value).join(','));
  check('sans recherche, toute la liste revient',
    search.filterByLabel(options, '').length === 4);
  check('et c’est une copie, pas la liste elle-même',
    search.filterByLabel(options, '') !== options);
});

/**
 * La hierarchie reelle du Cameroun, telle que le service Pays la rend :
 * region → departement → arrondissement. Un arrondissement n'est donc PAS un
 * enfant direct de la region.
 */
const CAMEROUN = [
  { id: 'centre', parentId: null, active: true, name: 'Centre' },
  { id: 'littoral', parentId: null, active: true, name: 'Littoral' },
  { id: 'mfoundi', parentId: 'centre', active: true, name: 'Mfoundi' },
  { id: 'yaounde1', parentId: 'mfoundi', active: true, name: 'Yaoundé 1' },
  { id: 'yaounde2', parentId: 'mfoundi', active: true, name: 'Yaoundé 2' },
  { id: 'lekie', parentId: 'centre', active: true, name: 'Lékié' },
  { id: 'wouri', parentId: 'littoral', active: true, name: 'Wouri' },
  { id: 'douala1', parentId: 'wouri', active: true, name: 'Douala 1' },
  { id: 'ancien', parentId: 'mfoundi', active: false, name: 'Zone retirée' },
];

scenario('F4.2 : la région d’abord, puis l’arrondissement de cette région', (check) => {
  const regions = search.regionsOf(CAMEROUN);
  check('seules les zones sans parent sont des régions',
    regions.map((item) => item.id).join(',') === 'centre,littoral',
    regions.map((item) => item.id).join(','));

  const centre = search.districtsOf(CAMEROUN, 'centre');
  check('l’arrondissement descend de la région, pas seulement en enfant direct',
    centre.some((item) => item.id === 'yaounde1'));
  check('une autre région ne fuit pas',
    !centre.some((item) => item.id === 'wouri' || item.id === 'douala1'));
  check('une zone inactive n’est plus proposée',
    !centre.some((item) => item.id === 'ancien'));
  check('sans région choisie, rien n’est proposé',
    search.districtsOf(CAMEROUN, null).length === 0);
  check('une région inconnue ne propose rien',
    search.districtsOf(CAMEROUN, 'inconnue').length === 0);
});

/**
 * DistrictListShowsOnlyLeavesTest — la liste ne mêle plus les échelons (F4 c).
 *
 * <p><strong>Le défaut.</strong> `districtsOf` rendait TOUT ce qui descend de la
 * région, donc les échelons intermédiaires avec : pour le Centre, « Mfoundi » —
 * un département — apparaissait dans la même liste que « Yaoundé 1 », son propre
 * arrondissement. Une liste qui mêle un département et les arrondissements qu'il
 * contient ne se lit pas, et choisir le département n'est pas choisir un
 * arrondissement.</p>
 *
 * <p>Une FEUILLE est une zone sans enfant actif : c'est le niveau le plus fin que
 * le service rend. Le critère est structurel, et ne dépend d'aucune numérotation
 * de niveau — tous les pays ne les emploient pas de la même façon.</p>
 */
scenario('DistrictListShowsOnlyLeavesTest', (check) => {
  const centre = search.districtsOf(CAMEROUN, 'centre').map((item) => item.id);

  check('« Mfoundi », département, n’apparaît plus', !centre.includes('mfoundi'),
    centre.join(','));
  check('« Yaoundé 1 » et « Yaoundé 2 », ses arrondissements, restent',
    centre.includes('yaounde1') && centre.includes('yaounde2'));
  // Un departement SANS arrondissement dans le referentiel est lui-meme la
  // feuille : le retirer laisserait la region sans aucun choix.
  check('« Lékié », sans enfant, reste proposée', centre.includes('lekie'));
  check('la liste exacte du Centre',
    centre.join(',') === 'yaounde1,yaounde2,lekie', centre.join(','));

  const littoral = search.districtsOf(CAMEROUN, 'littoral').map((item) => item.id);
  check('« Wouri », département, n’apparaît pas non plus', !littoral.includes('wouri'));
  check('« Douala 1 » reste', littoral.join(',') === 'douala1', littoral.join(','));

  /*
   * Un enfant INACTIF ne fait pas d'une zone un parent : une zone dont tous les
   * enfants ont ete retires redevient une feuille. Sans cela elle disparaitrait
   * des DEUX listes a la fois, et la region n'aurait plus rien a proposer.
   */
  const retires = [
    { id: 'nord', parentId: null, active: true, name: 'Nord' },
    { id: 'benoue', parentId: 'nord', active: true, name: 'Bénoué' },
    { id: 'garoua1', parentId: 'benoue', active: false, name: 'Garoua 1' },
  ];
  check('une zone dont tous les enfants sont retirés redevient une feuille',
    search.districtsOf(retires, 'nord').map((item) => item.id).join(',') === 'benoue',
    search.districtsOf(retires, 'nord').map((item) => item.id).join(','));

  // La recherche porte sur ce qui est propose : « yaounde » doit trouver un
  // arrondissement, jamais le departement qui n'y est plus.
  const trouves = search.filterByLabel(
    search.districtsOf(CAMEROUN, 'centre').map((item) => ({ label: item.name, value: item.id })),
    'yaounde');
  check('« yaounde » trouve les deux arrondissements', trouves.length === 2,
    trouves.map((item) => item.value).join(','));
});

scenario('F4.2 : le champ de recherche est dans le composant partagé', (check) => {
  const select = code('src/components/ui/FormSelect.tsx');
  check('il porte un champ de saisie', select.includes('<TextInput'));
  check('qui filtre par la règle partagée', /filterByLabel\(options, search\)/.test(select));
  check('au-delà d’un seuil nommé', /options\.length >= SEARCH_THRESHOLD/.test(select));
  check('le seuil est exporté, donc vérifiable', /export const SEARCH_THRESHOLD = 8;/.test(select));
  check('la recherche repart vide à chaque ouverture',
    /setOpen\(false\); setSearch\(''\);/.test(select));
  check('une recherche sans résultat le dit', select.includes('Aucun résultat pour'));
  // La feuille fait DEJA defiler son contenu et interdit un defilement vertical
  // de plus : en poser un ici casserait le geste sur Android.
  check('aucun défilement vertical de plus n’est ajouté', !select.includes('<ScrollView'));

  /*
   * F4 b. La cascade vit dans le COMPOSANT PARTAGE, plus dans l'ecran : c'est lui
   * que ce harnais verifie, et les ecrans sont verifies comme l'employant.
   */
  const fields = code('src/features/country/components/AdministrativeAreaFields.tsx');
  check('le composant propose la région', /label=\{`Région\$\{suffix\}`\}/.test(fields));
  check('puis l’arrondissement', /label=\{`Arrondissement\$\{suffix\}`\}/.test(fields));
  check('l’arrondissement attend la région',
    /!value\.regionId \? 'Choisissez d’abord une région'/.test(fields));
  check('les deux listes viennent de la règle partagée',
    /regionsOf\(areas\)/.test(fields) && /districtsOf\(areas, value\.regionId\)/.test(fields));
  check('la ville vient ensuite, puis le quartier',
    /label=\{`Ville\$\{suffix\}`\}/.test(fields) && /label="Quartier \/ localité \(facultatif\)"/.test(fields));
  // Changer de region rend un objet NEUF : l'arrondissement, la ville et la
  // localite disparaissent du meme geste, sans avoir a les vider un par un.
  check('changer de région vide tout ce qui en dépend',
    /onChange\(\{\n\s*regionId: selected\?\.id,\n\s*regionName: selected\?\.name,\n\s*administrativeAreaId: selected\?\.id,\n\s*\}\);/.test(fields));
  check('la ville se rattache à son parent direct, pas à la région',
    /isAdministrativeDescendant\(city\.administrativeAreaId, value\.administrativeAreaId, parents\)/.test(fields));

  const screen = code('src/app/(create)/suggest-place-step2.tsx');
  check('plus de liste à plat mêlant les deux niveaux',
    !screen.includes('Zone administrative (facultatif)'));
});

scenario('F4.2 : le même composant de liste partout', (check) => {
  /*
   * « Meme composant de liste partout » : on verifie qu'aucun ecran ne s'est
   * fabrique son propre selecteur a cote de FormSelect. Les listes de pays de
   * l'inscription et des preferences sont des cas a part, anterieurs, et elles
   * ne portent qu'UNE entree depuis F4.1 -- donc rien a chercher dedans.
   */
  const roots = ['src/app', 'src/components', 'src/features'];
  const files = [];
  const walk = (dir) => {
    const absolute = path.join(PROJECT_ROOT, dir);
    if (!fs.existsSync(absolute)) return;
    for (const entry of fs.readdirSync(absolute, { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (entry.name.endsWith('.tsx')) files.push(relative);
    }
  };
  roots.forEach(walk);

  const users = files.filter((relative) => code(relative).includes('<FormSelect'));
  check('plusieurs écrans partagent le composant', users.length >= 3, String(users.length));

  // Un seul fichier definit le composant : il n'en existe pas de copie.
  const definitions = files.filter((relative) => code(relative).includes('export function FormSelect'));
  check('le composant n’est défini qu’une fois', definitions.length === 1,
    definitions.join(', '));

  /*
   * F4 b. « Region puis arrondissement PARTOUT » : les quatre ecrans qui
   * proposent une ville ou une zone administrative emploient le MEME composant.
   * `add-place-step2` n'y figure pas, et c'est explique dans le rapport : il
   * travaille sur le referentiel de place-service, qui n'a aucun echelon
   * d'arrondissement et dont les identifiants ne sont pas ceux du service Pays.
   */
  const chaine = [
    'src/app/(create)/suggest-place-step2.tsx',
    'src/app/(profile)/edit-profile.tsx',
    'src/app/(explore)/preferences.tsx',
    'src/app/(auth)/register.tsx',
  ];
  for (const chemin of chaine) {
    check(`${chemin} : emploie l’enchaînement partagé`,
      code(chemin).includes('<AdministrativeAreaFields'));
    // Aucun ne refait la cascade dans son coin.
    check(`${chemin} : ne refait pas la cascade`,
      !code(chemin).includes('districtsOf(') && !code(chemin).includes('regionsOf('));
  }

  const definitionsCascade = files
    .filter((relative) => code(relative).includes('export function AdministrativeAreaFields'));
  check('l’enchaînement n’est défini qu’une fois', definitionsCascade.length === 1,
    definitionsCascade.join(', '));
});

runAll();
