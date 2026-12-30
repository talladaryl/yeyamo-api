/**
 * F5 — PLANNING (P9).
 *
 * <p><strong>F5.1, le constat.</strong> Une proposition de planning n'était pas
 * touchable : la carte était un `View` sans action. Et elle ne pouvait pas
 * l'être simplement — l'identifiant à employer n'est pas le même selon le type.
 * Pour un LIEU, `targetId` est l'identifiant de l'actif de catalogue, que la
 * fiche d'un lieu n'accepte pas : elle attend l'identifiant externe, que
 * catalog-service transportait déjà et que la projection ignorait.</p>
 *
 * <p><strong>F5.2, le constat.</strong> Chaque proposition portait la même icône
 * d'étincelles. Un hôtel, un concert et une table de restaurant se
 * ressemblaient trait pour trait, alors que le serveur transmet l'identifiant du
 * média de couverture avec chaque proposition.</p>
 *
 * <p><strong>F5.3, le constat.</strong> Le titre disait « Aventure au Cameroon ».
 * Le nom vient de la table `countries`, où le semis d'origine avait écrit le nom
 * anglais.</p>
 *
 * Exécution :  node scripts/tests/_test_adventure_plan_items.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative, root = PROJECT_ROOT) {
  return fs.readFileSync(path.join(root, relative), 'utf8').replace(/\r\n/g, '\n');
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
const serverCode = (relative) => strip(read(relative, SERVER_ROOT));

const target = require(PROJECT_ROOT + '/src/features/explore/adventure-target.ts');

scenario('F5.1 : chaque type ouvre la bonne fiche, avec le bon identifiant', (check) => {
  // Un LIEU s'ouvre par son identifiant EXTERNE, pas par celui de l'actif.
  check('un lieu ouvre sa fiche par l’identifiant externe',
    target.adventureTargetHref({ targetType: 'PLACE', targetId: 'asset-42', detailId: 'place-7' })
      === '/(places)/place-7',
    String(target.adventureTargetHref({ targetType: 'PLACE', targetId: 'asset-42', detailId: 'place-7' })));
  check('un événement ouvre la fiche d’une sortie',
    target.adventureTargetHref({ targetType: 'EVENT', targetId: 'e-1', detailId: 'e-1' })
      === '/(events)/e-1');
  check('une activité ouvre la fiche d’une offre',
    target.adventureTargetHref({ targetType: 'ACTIVITY', targetId: 'o-9', detailId: 'o-9' })
      === '/(offers)/o-9');

  /*
   * Un contenu culturel n'a pas de fiche a lui : la carte reste NON touchable.
   * Repondre a un appui par rien serait pire que de ne pas y repondre.
   */
  check('un contenu culturel n’est pas touchable',
    target.adventureTargetHref({ targetType: 'CULTURE_CONTENT', targetId: 'c-1', detailId: 'c-1' }) === null);

  // Un planning enregistre AVANT F5.1 ne porte pas d'identifiant de fiche :
  // on retombe sur la cible, ce qui reste juste pour un evenement.
  check('sans identifiant de fiche, on retombe sur la cible',
    target.adventureTargetHref({ targetType: 'EVENT', targetId: 'e-2', detailId: null })
      === '/(events)/e-2');
  check('un identifiant vide ne produit aucune adresse',
    target.adventureTargetHref({ targetType: 'PLACE', targetId: '', detailId: '   ' }) === null);
  check('l’identifiant est échappé',
    target.adventureTargetHref({ targetType: 'PLACE', targetId: 'a b/c', detailId: 'a b/c' })
      === '/(places)/a%20b%2Fc',
    String(target.adventureTargetHref({ targetType: 'PLACE', targetId: 'a b/c', detailId: 'a b/c' })));
});

scenario('F5.1 : la carte est touchable, et le serveur dit quelle fiche ouvrir', (check) => {
  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('la carte vit dans son propre composant', screen.includes('function RecommendationCard('));
  check('elle devient touchable quand une fiche existe',
    /href\n?\s*\? <TouchableOpacity onPress=\{\(\) => router\.push\(href as Href\)\}/.test(screen));
  check('et reste un simple cadre sinon', /: <View className=\{className\} style=\{style\}>/.test(screen));
  check('l’adresse vient de la règle partagée', /adventureTargetHref\(recommendation\)/.test(screen));
  check('un chevron annonce qu’on peut l’ouvrir', /href \? <Icon name="chevron-forward"/.test(screen));

  const response = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/application/adventure/AdventureRecommendationResponse.java');
  check('la réponse porte l’identifiant de fiche', /String detailId\)/.test(response));

  const service = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/application/adventure/AdventurePlanService.java');
  check('il vaut l’identifiant externe quand il existe',
    /candidate\.externalId\(\) != null \? candidate\.externalId\(\) : candidate\.targetId\(\)/.test(service));
  check('un planning enregistré le conserve', /item\.setExternalId\(response\.detailId\(\)\)/.test(service));
  check('et une relecture retombe sur la cible à défaut',
    /item\.getExternalId\(\) != null \? item\.getExternalId\(\) : item\.getTargetId\(\)/.test(service));

  const consumer = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/infrastructure/messaging/RecommendationEventConsumer.java');
  check('la projection lit enfin l’identifiant externe du catalogue',
    /text\(payload, "externalId", null\)\)\);/.test(consumer));

  const migration = read('../recommendation-service/src/main/resources/db/migration/V10__adventure_detail_identifier.sql', PROJECT_ROOT);
  check('la migration ajoute la colonne aux deux tables',
    /ALTER TABLE recommendation_candidates\n\s*ADD COLUMN IF NOT EXISTS external_id/.test(migration)
    && /ALTER TABLE adventure_plan_items\n\s*ADD COLUMN IF NOT EXISTS external_id/.test(migration));
  const sqlMigration = migration.split('\n').filter((line) => !line.trim().startsWith('--')).join('\n');
  check('elle est rejouable', (sqlMigration.match(/IF NOT EXISTS/g) ?? []).length === 2,
    String((sqlMigration.match(/IF NOT EXISTS/g) ?? []).length));
  check('elle n’efface rien', !/DELETE|TRUNCATE|DROP/i.test(sqlMigration));
});

scenario('F5.2 : la couverture remplace l’icône d’étoile', (check) => {
  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('la couverture est affichée', /mediaThumbnailUrl\(recommendation\.imageMediaId\)/.test(screen));
  check('plus d’icône d’étincelles pour tout le monde', !screen.includes('sparkles-outline'));
  check('le repli est un aplat, pas un dégradé',
    !screen.includes('Gradient') && /backgroundColor: colors\.elevated/.test(screen));
  check('et son icône suit la nature de la proposition',
    /fallbackIcon\(recommendation\.targetType\)/.test(screen) && screen.includes('function fallbackIcon('));
  // Un repli par categorie ne vaut QUE sans couverture : avec une image, aucune
  // icone ne se superpose.
  check('le repli n’apparaît que sans couverture',
    /recommendation\.imageMediaId\n?\s*\? <Image/.test(screen));

  const types = code('src/features/explore/adventure.types.ts');
  check('le type porte l’identifiant du média', /imageMediaId: string \| null;/.test(types));

  const consumer = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/infrastructure/messaging/RecommendationEventConsumer.java');
  check('le serveur transmet la couverture d’un événement', /uuid\(payload, "coverMediaId"\)/.test(consumer));
  check('et celle d’un lieu ou d’une activité', /firstUuid\(payload, "mediaIds"\)/.test(consumer));
});

scenario('F5.3 : « Cameroun », en français', (check) => {
  const migration = read('../country-config-service/src/main/resources/db/migration/V9__french_country_names.sql', PROJECT_ROOT);
  check('le nom est corrigé', /SET name = 'Cameroun'/.test(migration));
  check('le nom officiel aussi', /SET official_name = 'République du Cameroun'/.test(migration));
  // La condition sur le litteral anglais est ce qui empeche d'ecraser le choix
  // d'un administrateur, et ce qui rend la migration rejouable.
  check('seule la valeur exacte du semis est touchée',
    /WHERE code = 'CM' AND name = 'Cameroon'/.test(migration)
    && /WHERE code = 'CM' AND official_name = 'Republic of Cameroon'/.test(migration));
  check('elle n’efface rien',
    !/DELETE|TRUNCATE|DROP/i.test(migration.split('\n').filter((line) => !line.trim().startsWith('--')).join('\n')));

  // Aucune fuite du nom ANGLAIS dans ce que l'application affiche.
  const roots = ['src/app', 'src/components', 'src/features'];
  const offenders = [];
  const walk = (dir) => {
    const absolute = path.join(PROJECT_ROOT, dir);
    if (!fs.existsSync(absolute)) return;
    for (const entry of fs.readdirSync(absolute, { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (/\.tsx?$/.test(entry.name) && code(relative).includes('Cameroon')) offenders.push(relative);
    }
  };
  roots.forEach(walk);
  check('aucun « Cameroon » dans l’application', offenders.length === 0, offenders.join(', '));

  const screen = code('src/app/(explore)/adventure-plan.tsx');
  check('le nom du pays vient du serveur, pas d’une table locale',
    /countries\.data \?\? \[\]\)\.find\(\(country\) => country\.code === criteria\?\.countryCode\)\?\.name/.test(screen));
  check('faute de nom, le titre n’écrit jamais le code',
    /: `Aventure du \$\{period\}`/.test(screen));
});

runAll();
