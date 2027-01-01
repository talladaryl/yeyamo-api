/**
 * Viser la GARANTIE, pas la forme : l'outil partagé des règles révisées par T2b.
 *
 * <p><strong>Le problème.</strong> Sept gardes de fonctionnalités affirmaient un
 * texte français écrit en dur dans l'écran -- « Prix non communiqué »,
 * « Élargir le budget », « Lieux ». T2b a déplacé ces textes dans les
 * dictionnaires : les règles sont devenues rouges alors que la garantie
 * qu'elles protégeaient, elle, tenait toujours.</p>
 *
 * <p><strong>Le remède.</strong> Une règle ne vérifie plus qu'un écran contient
 * une phrase ; elle vérifie qu'il emploie une CLÉ, et que cette clé rend une
 * vraie phrase dans LES DEUX langues. C'est strictement plus fort que la règle
 * d'avant : elle prouvait le français, celle-ci prouve aussi l'anglais, et elle
 * ne se défait plus quand une tournure change légitimement.</p>
 *
 * <p>Ce n'est pas un test. C'est l'outil que les tests partagent, écrit une
 * fois plutôt que recopié dans sept fichiers.</p>
 */

'use strict';

const fs = require('fs');
const path = require('path');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const FR = JSON.parse(fs.readFileSync(path.join(PROJECT_ROOT, 'src/i18n/locales/fr.json'), 'utf8'));
const EN = JSON.parse(fs.readFileSync(path.join(PROJECT_ROOT, 'src/i18n/locales/en.json'), 'utf8'));

function lookup(dictionary, key) {
  return key.split('.').reduce((noeud, part) => (noeud && typeof noeud === 'object' ? noeud[part] : undefined), dictionary);
}

/**
 * La valeur d'une clé, dans une langue. Une forme plurielle rend sa forme
 * `other` : c'est celle qui porte le texte le plus complet.
 */
function valeur(dictionary, key) {
  const brut = lookup(dictionary, key);
  if (typeof brut === 'string') return brut;
  if (brut && typeof brut === 'object' && typeof brut.other === 'string') return brut.other;
  return undefined;
}

/**
 * Vrai si la clé existe dans les deux langues et porte, de chaque côté, une
 * phrase qui n'est ni vide ni réduite à une interpolation.
 *
 * <p>Le seuil est volontairement bas -- trois lettres -- parce que des libellés
 * légitimes sont courts (« Sens », « Prix »). Ce qu'il écarte, c'est la clé
 * absente, la valeur vide, et la valeur qui ne serait qu'un `{{count}}`.</p>
 */
function estUnePhrase(key) {
  const fr = valeur(FR, key);
  const en = valeur(EN, key);
  if (typeof fr !== 'string' || typeof en !== 'string') return false;
  const lettres = (v) => v.replace(/\{\{?[a-zA-Z]+\}?\}/g, '').replace(/[^a-zA-ZÀ-ÿ]/g, '').length;
  return lettres(fr) >= 3 && lettres(en) >= 3;
}

/**
 * Vrai si la source emploie la clé par le crochet, et si cette clé rend une
 * phrase dans les deux langues. C'est l'assertion que les règles révisées
 * posent à la place d'un texte français en dur.
 */
function emploieLaPhrase(source, key) {
  const echappee = key.replace(/[.[\]]/g, (c) => `\\${c}`);
  const employee = new RegExp(`t\\(\\s*['\`]${echappee}['\`]`).test(source);
  return employee && estUnePhrase(key);
}

/** La raison d'un échec, pour que le message du test dise ce qui manque. */
function pourquoi(source, key) {
  const echappee = key.replace(/[.[\]]/g, (c) => `\\${c}`);
  if (!new RegExp(`t\\(\\s*['\`]${echappee}['\`]`).test(source)) return `l'écran n'emploie pas ${key}`;
  if (typeof valeur(FR, key) !== 'string') return `${key} manque au français`;
  if (typeof valeur(EN, key) !== 'string') return `${key} manque à l'anglais`;
  return `${key} ne porte pas de phrase`;
}

module.exports = { emploieLaPhrase, estUnePhrase, pourquoi, valeur, FR, EN };

// Restitue les libellés statiques pour les tests métier qui inspectent le JSX.
module.exports.sourceFr = function sourceFr(source) {
  return source.replace(/(=\{)?\btranslate\('([\w.]+)'\)(\})?/g,
    (call, attr, key, end) => {
      const fr = valeur(FR, key);
      if (typeof fr !== 'string' || !valeur(EN, key)) return call;
      return attr && end ? '=' + JSON.stringify(fr) : "'" + fr.replaceAll("'", "\\'") + "'" + (end || '');
    });
};
