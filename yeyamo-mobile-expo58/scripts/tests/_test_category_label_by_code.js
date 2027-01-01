/**
 * T2b.1 — le nom d'une catégorie se traduit par son CODE, jamais par son libellé.
 *
 * <p><strong>Le défaut.</strong> Sur l'Explorer en anglais, les catégories
 * restaient « Commerce », « Culture », « Hôtel », « Loisir », « Nature ». Elles
 * viennent de place-service, et le mobile affichait le nom tel quel. Le libellé
 * vivait de surcroît dans une constante de module de `place-cover.ts`, en
 * français : il ne pouvait pas changer de langue.</p>
 *
 * <p><strong>La règle.</strong> La traduction part du SLUG, qui est unique en
 * base et ne bouge pas. Elle ne part JAMAIS du nom français : celui-ci peut être
 * corrigé par un administrateur, et il change de casse et d'accent selon la
 * saisie. Un code que le mobile ne connaît pas se replie sur le nom du serveur,
 * jamais sur du vide ni sur le code technique.</p>
 *
 * Exécution :  node scripts/tests/_test_category_label_by_code.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('CategoryLabelByCodeTest');

const { categoryLabel, COVERED_CATEGORIES } = require(PROJECT_ROOT + '/src/features/places/place-cover.ts');
const { useLanguageStore } = require(PROJECT_ROOT + '/src/features/language/language.store.ts');
const { memory } = require('./_test_bootstrap');

const FR = JSON.parse(fs.readFileSync(path.join(PROJECT_ROOT, 'src/i18n/locales/fr.json'), 'utf8'));
const EN = JSON.parse(fs.readFileSync(path.join(PROJECT_ROOT, 'src/i18n/locales/en.json'), 'utf8'));

function lire(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, (bloc) => bloc.replace(/[^\n]/g, ''))
    .split('\n')
    .filter((ligne) => !ligne.trim().startsWith('//'))
    .join('\n');
}

/** Les six slugs semés par `place-service/V9__seed_core_place_categories.sql`. */
const SLUGS_SEMES = ['hotel', 'restaurant', 'culture', 'loisir', 'commerce', 'nature'];

scenario('Une catégorie connue est traduite par son code', (check) => {
  for (const slug of SLUGS_SEMES) {
    const fr = categoryLabel(slug, 'fr');
    const en = categoryLabel(slug, 'en');
    check(`${slug} — les deux langues répondent`,
      typeof fr === 'string' && fr.length > 1 && typeof en === 'string' && en.length > 1,
      `${fr} / ${en}`);
    check(`${slug} — le code brut n'est jamais affiché tel quel`,
      fr !== slug && en !== slug, `${fr} / ${en}`);
  }
  // « Hôtel » devient « Hotel », « Loisir » devient « Leisure » : au moins une
  // categorie DOIT differer, sinon rien n'est reellement traduit.
  const differentes = SLUGS_SEMES.filter((slug) => categoryLabel(slug, 'fr') !== categoryLabel(slug, 'en'));
  check('au moins trois catégories changent réellement de langue', differentes.length >= 3,
    differentes.join(', '));
});

scenario('Une catégorie inconnue rend le nom du serveur', (check) => {
  const inconnue = { slug: 'thermalisme', name: 'Thermalisme' };
  check('le nom du serveur est rendu tel quel',
    categoryLabel(inconnue, 'en') === 'Thermalisme', categoryLabel(inconnue, 'en'));
  check('et il ne dépend pas de la langue',
    categoryLabel(inconnue, 'fr') === categoryLabel(inconnue, 'en'));
  // Un code NU, sans nom : la chaine reste vide. Mieux vaut la seule localite
  // qu'un code technique affiche a l'utilisateur.
  check('un code nu et inconnu ne rend rien', categoryLabel('thermalisme', 'en') === '');
  check('ni une catégorie absente', categoryLabel(null, 'en') === '' && categoryLabel(undefined, 'fr') === '');
  // Le repli lit aussi `label`, la forme que rend `mapCategory` de l'Explorer.
  check('le repli accepte aussi « label »',
    categoryLabel({ slug: 'thermalisme', label: 'Thermalisme' }, 'en') === 'Thermalisme');
});

scenario('Le code est lu sous toutes ses formes, et il est insensible à la casse', (check) => {
  check('un slug nu', categoryLabel('hotel', 'en') === categoryLabel({ slug: 'hotel' }, 'en'));
  check('un slug en majuscules', categoryLabel('HOTEL', 'en') === categoryLabel('hotel', 'en'));
  check('un slug entouré d’espaces', categoryLabel('  hotel  ', 'en') === categoryLabel('hotel', 'en'));
  check('le champ « code »', categoryLabel({ code: 'hotel' }, 'en') === categoryLabel('hotel', 'en'));
  // L'Explorer met le slug dans `id` : `mapCategory` ecrit `id: item.slug`.
  check('le champ « id » quand c’est une chaîne', categoryLabel({ id: 'hotel' }, 'en') === categoryLabel('hotel', 'en'));
  check('un « id » numérique n’est pas pris pour un code',
    categoryLabel({ id: 3, name: 'Culture du serveur' }, 'en') === 'Culture du serveur');
});

scenario('AUCUNE comparaison ne se fait sur le libellé français', (check) => {
  /*
   * C'est la règle de fond. Si le code comparait « Hôtel » pour décider
   * d'afficher « Hotel », la traduction se déferait au premier administrateur
   * qui corrige un nom en base. Les libellés n'ont donc rien à faire dans le
   * code : ils vivent au dictionnaire, et le code ne connaît que des slugs.
   */
  const source = strip(lire('src/features/places/place-cover.ts'));
  for (const libelle of ['Hôtel', 'Restaurant', 'Lieu culturel', 'Lieu de loisir', 'Commerce', 'Site naturel', 'Nature']) {
    check(`« ${libelle} » n’est plus écrit dans place-cover.ts`, !source.includes(libelle), libelle);
  }
  check('la carte d’icônes ne porte plus de libellé', !/label:\s*'/.test(source));
  check('les six slugs y sont, eux', SLUGS_SEMES.every((slug) => source.includes(`${slug}:`)),
    SLUGS_SEMES.filter((slug) => !source.includes(`${slug}:`)).join(', '));
});

scenario('Les six slugs du serveur ont leur clé, des deux côtés', (check) => {
  for (const slug of SLUGS_SEMES) {
    check(`places.categories.${slug} existe en français`, typeof FR.places?.categories?.[slug] === 'string');
    check(`places.categories.${slug} existe en anglais`, typeof EN.places?.categories?.[slug] === 'string');
  }
  // Le harnais et la fonction parlent du MEME inventaire.
  check('COVERED_CATEGORIES est exactement cet inventaire',
    [...COVERED_CATEGORIES].sort().join(',') === [...SLUGS_SEMES].sort().join(','),
    [...COVERED_CATEGORIES].join(', '));
  // Aucune cle orpheline : une cle sans slug serait un libelle que rien n'affiche.
  const orphelines = Object.keys(FR.places?.categories ?? {}).filter((slug) => !SLUGS_SEMES.includes(slug));
  check('aucune clé sans catégorie', orphelines.length === 0, orphelines.join(', '));
});

scenario('La langue courante sert de repli, pour les appels qui n’en passent pas', async (check) => {
  memory.clear();
  await useLanguageStore.getState().hydrateLanguage();

  await useLanguageStore.getState().setLanguage('en', 'settings');
  const sansLangue = categoryLabel('hotel');
  check('sans paramètre, la langue du store s’applique', sansLangue === categoryLabel('hotel', 'en'),
    sansLangue);

  await useLanguageStore.getState().setLanguage('fr', 'settings');
  check('et elle suit un changement', categoryLabel('hotel') === categoryLabel('hotel', 'fr'),
    categoryLabel('hotel'));
});

scenario('Chaque surface qui montre une catégorie passe par la fonction', (check) => {
  /*
   * La règle n'a de valeur que si AUCUN écran ne contourne la fonction. Ces
   * fichiers affichaient le nom du serveur en clair : chacun doit désormais
   * appeler `categoryLabel`.
   */
  const SURFACES = [
    ['src/app/(tabs)/explore.tsx', 'la carte d’un lieu sur l’Explorer'],
    ['src/components/explore/TrendingPlaceCard.tsx', 'la carte « tendances »'],
    ['src/components/explore/CategoryCard.tsx', 'le rail des catégories'],
    ['src/components/explore/PlaceListItem.tsx', 'la liste des lieux'],
    ['src/components/collections/CollectionPlaceItem.tsx', 'une collection'],
    ['src/components/profile/FavoritePlaceCard.tsx', 'les favoris'],
    ['src/components/partner-shared/PlacePicker.tsx', 'le sélecteur de l’espace partenaire'],
    ['src/features/places/place.categories.ts', 'les options des formulaires'],
  ];
  for (const [relative, quoi] of SURFACES) {
    const source = strip(lire(relative));
    check(`${quoi} appelle categoryLabel`, /categoryLabel\s*\(/.test(source), relative);
    /*
     * Le motif vise un NŒUD DE TEXTE, donc une accolade précédée du chevron qui
     * ferme la balise. Sans cette précision il accusait `category={category}`,
     * une prop, et `{ category }`, un paramètre de route -- ni l'un ni l'autre
     * n'affiche quoi que ce soit.
     */
    check(`${quoi} n’affiche plus le nom brut`,
      !/>\s*\{\s*(place\.)?category(\.name|Name)?\s*\}/.test(source)
      && !/>\s*\{\s*category\.(name|label)\s*\}/.test(source),
      relative);
  }
});

scenario('Le serveur envoie le slug, et le mobile le lit', (check) => {
  const dto = lire('../place-service/src/main/java/com/yeyamo_mobile/api/place_service/dto/PlaceSummaryResponse.java');
  check('le résumé porte categorySlug', /String categorySlug/.test(dto));
  check('et il vient du slug de la catégorie, pas de son nom',
    /place\.getCategory\(\) != null \? place\.getCategory\(\)\.getSlug\(\) : null/.test(dto));
  check('le champ est AJOUTÉ en fin de record', dto.indexOf('categorySlug') > dto.indexOf('coverMediaId'));

  const api = strip(lire('src/features/places/places.api.ts'));
  check('le mobile le déclare', /categorySlug\?: string \| null;/.test(api));
  check('et il préfère le slug au nom, sans perdre le repli',
    /category: item\.categorySlug \?\? item\.categoryName,/.test(api)
    && /categoryName: item\.categoryName,/.test(api));
});

scenario('La valeur ENVOYÉE au serveur ne change pas avec la langue', (check) => {
  /*
   * Piège : `suggest-place-step1.tsx` envoie la valeur de l'option choisie, et
   * il prenait le LIBELLÉ. Traduire le libellé aurait traduit la DONNÉE -- un
   * anglophone aurait suggéré la catégorie « Hotel » au lieu de « Hôtel ».
   */
  const options = strip(lire('src/features/places/place.categories.ts'));
  check('les options portent aussi le nom du serveur', /name: category\.name,/.test(options));

  const ecran = strip(lire('src/app/(create)/suggest-place-step1.tsx'));
  check('et c’est LUI que l’écran envoie, pas le libellé',
    /value: item\.name/.test(ecran) && !/value: item\.label/.test(ecran));
});

scenario('La suggestion garde le nom métier et retraduit le récapitulatif', (check) => {
  const step = strip(lire('src/app/(create)/suggest-place-step1.tsx'));
  const review = strip(lire('src/app/(create)/suggest-place-review.tsx'));
  check('sélecteur réactif', step.includes('categories.data ?? [], language'));
  check('récapitulatif traduit', review.includes('item.name === placeForm.category') && review.includes('selectedCategory?.label'));
  check('nom transmis', review.includes('category: placeForm.category?.trim() || undefined'));
});

runAll();
