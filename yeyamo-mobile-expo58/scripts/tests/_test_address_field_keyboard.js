/**
 * H2 3.2 — le champ « Nom du lieu » qui faisait sauter le clavier.
 *
 * <p><strong>La cause.</strong> Un effet dépendait de `manualName`, donc il
 * partait à CHAQUE frappe et appelait `onChange` avec un objet neuf. Le parent
 * écrivait alors son état (`setAddress`) à chaque lettre, redessinait toute
 * l'étape — carte native comprise — et le champ perdait le focus : il fallait
 * rouvrir le clavier pour taper le caractère suivant.</p>
 *
 * <p>Les deux autres hypothèses du cahier sont écartées, et la preuve est dans le
 * fichier : `PositionPreview` est défini au niveau MODULE (ce n'est donc pas un
 * composant recréé au rendu) et aucune `key` ne change pendant la saisie.</p>
 *
 * Execution :  node scripts/tests/_test_address_field_keyboard.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const assert = require('assert');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
const source = read('src/components/location/AddressPicker.tsx');

const { scenario, runAll } = createRunner('H2 3.2 — saisie et clavier');

scenario('Aucun effet ne remonte au parent à chaque frappe', () => {
  /*
   * La règle : `manualName` ne doit figurer dans AUCUNE liste de dépendances
   * d'effet. S'il y revient, le parent se remettra à écrire son état par lettre,
   * et le clavier se remettra à sauter.
   */
  const effects = [...source.matchAll(/useEffect\([\s\S]{0,900}?\}\s*,\s*\[([^\]]*)\]\)/g)]
    .map((match) => match[1].replace(/\s+/g, ' ').trim());
  const offenders = effects.filter((deps) => /\bmanualName\b/.test(deps));
  assert.deepEqual(offenders, [], `effets dépendant de la saisie : ${offenders.join(' | ')}`);
});

scenario('Le nom remonte à la FIN de la saisie, pas pendant', () => {
  assert.ok(source.includes('const pushManualName = useCallback('));
  assert.ok(source.includes('onEndEditing={pushManualName}'), 'quand la saisie se termine');
  assert.ok(source.includes('onBlur={pushManualName}'), 'et quand le champ est quitté');
  // Et au démontage : quelqu'un peut toucher « Continuer » sans fermer le clavier.
  assert.ok(source.includes('useEffect(() => () => { latestPush.current(); }, []);'));
});

scenario('La valeur saisie n’est jamais perdue', () => {
  // Le champ reste piloté par l'état local : différer la REMONTÉE ne touche pas
  // à ce qui est affiché.
  assert.ok(source.includes('value={manualName}'));
  assert.ok(source.includes('onChangeText={setManualName}'));
});

scenario('Une position sans nom dit au parent qu’il n’a pas d’adresse', () => {
  // Sans cet effet, l'écran croirait avoir une adresse utilisable alors que le
  // champ est vide : c'est ce que l'ancien effet faisait, en plus du reste.
  const guard = source.slice(source.indexOf('if (!search.manualPosition) return;'));
  assert.ok(guard.includes('if (manualName.trim()) return;'));
  assert.ok(guard.includes('onChange(null);'));
  // Il ne dépend QUE de la position : c'est ce qui le rend inoffensif.
  assert.ok(/onChange\(null\);[\s\S]{0,180}\[search\.manualPosition\]\);/.test(guard));
});

scenario('La carte ne se redessine pas pour une frappe', () => {
  assert.ok(source.includes('const PositionPreview = memo(function PositionPreview('),
    'une carte native est coûteuse, et c’est elle qui reprenait le focus');
  // Ses deux propriétés sont des nombres : la comparaison par défaut suffit.
  assert.ok(source.includes('{ latitude, longitude }: { latitude: number; longitude: number }'));
});

scenario('Les deux autres hypothèses du cahier sont écartées', () => {
  // 1. Un composant défini dans le rendu : non, il est au niveau module.
  const componentStart = source.indexOf('export function AddressPicker');
  const previewStart = source.indexOf('const PositionPreview = memo(');
  assert.ok(previewStart > componentStart, 'PositionPreview est après, donc hors du composant');
  const body = source.slice(componentStart, previewStart);
  assert.ok(!/\n\s{2}(function|const)\s+[A-Z]\w*\s*[=(]/.test(body),
    'aucun composant n’est défini dans le rendu');

  // 2. Une `key` qui change : aucune clé ne dépend de la saisie.
  const keys = [...source.matchAll(/key=\{([^}]*)\}/g)].map((match) => match[1]);
  assert.deepEqual(keys.filter((key) => /manualName|address/.test(key)), []);
});

scenario('Aucun autre formulaire ne porte le même défaut', () => {
  /*
   * Le relevé est refait ici, et non une fois pour toutes : un nouvel écran qui
   * remonterait sa saisie au parent par effet referait sauter le clavier.
   */
  const offenders = [];
  const walk = (dir) => {
    for (const entry of fs.readdirSync(path.join(PROJECT_ROOT, dir), { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) { walk(relative); continue; }
      if (!/\.tsx$/.test(entry.name)) continue;
      const code = read(relative);
      for (const match of code.matchAll(/useEffect\([\s\S]{0,700}?\}\s*,\s*\[([^\]]*)\]\)/g)) {
        const [, deps] = match;
        const body = match[0];
        if (!/\bon[A-Z]\w*\(/.test(body)) continue;
        if (/\b(manualName|draftName|inputValue|fieldValue)\b/.test(deps)) offenders.push(relative);
      }
    }
  };
  ['src/app', 'src/components'].forEach(walk);
  assert.deepEqual([...new Set(offenders)], [], `formulaires à corriger : ${offenders.join(', ')}`);
});

runAll();
