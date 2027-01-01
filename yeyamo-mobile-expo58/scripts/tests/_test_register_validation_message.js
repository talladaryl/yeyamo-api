/**
 * G0.5 — le numero part au format E.164, et un refus nomme son champ.
 *
 * <p><strong>La cause racine.</strong> `(auth)/register.tsx:107` construisait le
 * format international ; `(auth)/register-partner.tsx:78` envoyait
 * `phone.trim() || undefined`, donc le texte brut. Le serveur exige
 * `\+[1-9]\d{1,14}` (`AuthService.validateRegisterRequest:597`) : un numero
 * local, un numero a zero de tete, ou meme un numero international ESPACE
 * repartait en 400 `PHONE_INVALID` en sept millisecondes. C'est R02.</p>
 *
 * <p><strong>Ce que ce harnais verifie.</strong> La mise en forme elle-meme, sur
 * le VRAI module partage ; que les deux ecrans l'appellent, au lieu de dire la
 * regle chacun a sa facon ; et que les six codes de refus de l'inscription ont
 * tous leur message francais, sans quoi la personne verrait « cette demande n'a
 * pas pu etre traitee » la ou le serveur a dit exactement ce qui n'allait pas.</p>
 *
 * Execution :  node scripts/tests/_test_register_validation_message.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('RegisterValidationErrorShowsFieldMessageTest');

function read(relative) {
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
const code = (relative) => strip(read(relative));

const { toE164, normalizeLoginIdentifier } = require(PROJECT_ROOT + '/src/features/auth/phone.ts');
const { getUserMessage } = require(PROJECT_ROOT + '/src/services/api/errors.ts');

/** Le motif que le serveur exige, recopie de `RegisterRequest.phone`. */
const E164 = /^\+[1-9]\d{1,14}$/;

scenario('Les trois formes que l’ecran partenaire envoyait deviennent du E.164', (check) => {
  const cases = [
    ['655123456', '+237655123456', 'un numero local'],
    ['0655123456', '+237655123456', 'un numero a zero de tete'],
    ['+237 655 123 456', '+237655123456', 'un numero international espace'],
    ['6 55 12 34 56', '+237655123456', 'un numero local espace'],
    ['(237) 655-123-456', '+237655123456', 'un numero a separateurs'],
    ['00237655123456', '+237655123456', 'l’ancienne forme internationale'],
  ];
  for (const [input, expected, quoi] of cases) {
    const result = toE164(input, '+237');
    check(`${quoi} : « ${input} » devient « ${expected} »`, result === expected, String(result));
    check(`${quoi} satisfait le motif du serveur`, E164.test(String(result)), String(result));
  }
});

scenario('Un numero absent reste absent, il n’est pas invente', (check) => {
  check('une chaine vide ne donne rien', toE164('', '+237') === undefined);
  check('des espaces seuls ne donnent rien', toE164('   ', '+237') === undefined);
  check('null ne donne rien', toE164(null, '+237') === undefined);
  check('undefined ne donne rien', toE164(undefined, '+237') === undefined);
  /*
   * Le telephone est FACULTATIF a l'inscription : `undefined` est la bonne
   * reponse, pas une chaine vide. `auth.api.ts` la transforme en `null`, et le
   * serveur n'exige le motif que si le champ a du texte.
   */
  check('une chaine vide ne devient jamais l’indicatif seul', toE164('', '+237') !== '+237');
});

scenario('Sans indicatif connu, rien n’est devine', (check) => {
  // Le jour ou un second pays s'ouvre, inventer « +237 » enverrait un numero
  // faux. On laisse passer, et le serveur dira non avec son code.
  check('un numero local reste tel quel', toE164('655123456', null) === '655123456');
  check('un numero deja international est conserve',
    toE164('+237655123456', null) === '+237655123456');
  check('et celui-la satisfait quand meme le motif',
    E164.test(String(toE164('+237655123456', null))));
});

scenario('Les deux ecrans passent par le MEME module', (check) => {
  const explorer = code('src/app/(auth)/register.tsx');
  const partner = code('src/app/(auth)/register-partner.tsx');

  for (const [relative, source] of [['register.tsx', explorer], ['register-partner.tsx', partner]]) {
    check(`${relative} importe toE164`, source.includes("from '@/features/auth/phone'"));
    check(`${relative} l’appelle`, /toE164\(/.test(source));
  }

  // L'ancienne construction a la main a disparu : deux facons de dire la regle
  // est exactement ce qui a produit l'ecart.
  check('plus aucune construction d’indicatif a la main',
    !/callingCode \?\? ''\}\$\{/.test(explorer));
  check('l’ecran partenaire n’envoie plus le texte brut',
    !/phone: phone\.trim\(\) \|\| undefined/.test(partner), 'phone.trim() subsiste');
  check('le dossier partenaire porte le meme numero mis en forme',
    /contactPhone: toE164\(phone, callingCode\)/.test(partner));
});

scenario('L’indicatif vient de la liste des pays, sans requete de plus', (check) => {
  const hooks = code('src/features/country/country.hooks.ts');
  check('le crochet existe', /export function useCountryCallingCode\(/.test(hooks));
  check('il lit la MEME liste que useCountryName',
    /useCountryCallingCode[\s\S]{0,400}?const countries = useCountries\(\);/.test(hooks));
  check('il rend null plutot que de deviner',
    /useCountryCallingCode[\s\S]{0,600}?\?\? null;/.test(hooks));
  check('l’ecran partenaire s’en sert',
    /const callingCode = useCountryCallingCode\(countryCode\);/
      .test(code('src/app/(auth)/register-partner.tsx')));
});

scenario('Les six refus de l’inscription nomment leur champ, en francais', (check) => {
  /*
   * Les six codes que `validateRegisterRequest` peut lever. Sans traduction, la
   * personne lirait le message generique alors que le serveur a dit exactement
   * quel champ refaire.
   */
  const refusals = [
    ['PHONE_INVALID', 'telephone'],
    ['WEAK_PASSWORD', 'mot de passe'],
    ['COUNTRY_REQUIRED', 'pays'],
    ['IDENTIFIER_REQUIRED', 'identifiant'],
    ['DISPLAY_NAME_INVALID', 'nom affiche'],
    ['TIMEZONE_INVALID', 'fuseau horaire'],
  ];
  for (const [serverCode, quoi] of refusals) {
    const message = getUserMessage({ code: serverCode, message: '' });
    check(`${serverCode} a un message (${quoi})`,
      typeof message === 'string' && message.length > 10, String(message));
    check(`${serverCode} ne rend pas le message generique`,
      !/n’a pas pu être traitée|n'a pas pu être traitée/.test(String(message)), String(message));
    check(`${serverCode} ne rend pas son propre code`, !String(message).includes(serverCode),
      String(message));
  }
});

scenario('Aucun message du mobile n’est doublement encode', (check) => {
  // Le serveur portait « Le numÃ©ro doit Ãªtre au format E.164 » en dur
  // (`AuthService:598`). La meme faute cote mobile passerait inapercue.
  const table = read('src/services/api/errors.ts') + JSON.stringify(require('./_i18n_phrase').FR.errors);
  const offenders = table.split('\n')
    .map((line, index) => [index + 1, line])
    .filter(([, line]) => /Ã|Â/.test(line));
  check('aucune ligne doublement encodee', offenders.length === 0,
    offenders.map(([line]) => line).join(', '));
});

scenario('A la connexion, les deux orthographes du numero deviennent le meme identifiant', (check) => {
  /*
   * G1 point 1. L'ecran annonce « Email ou numero de telephone », et le serveur
   * cherche l'identifiant tel quel. L'inscription n'enregistrant que du E.164,
   * quelqu'un inscrit sous « +237655123456 » qui tapait « 655123456 » lisait
   * « Identifiant ou mot de passe invalide » -- un message qui accuse son mot de
   * passe. La mise au format se fait donc avant l'envoi, avec l'indicatif que le
   * client connait et que le serveur, lui, ne connait pas.
   */
  for (const typed of ['655123456', '0655123456', '6 55 12 34 56', '+237 655 123 456', '237655123456']) {
    check(`« ${typed} » devient « +237655123456 »`,
      normalizeLoginIdentifier(typed, '+237') === '+237655123456',
      String(normalizeLoginIdentifier(typed, '+237')));
  }
});

scenario('Une adresse, un pseudonyme et le vide traversent intacts', (check) => {
  const untouched = ['personne@example.com', 'awa', 'awa.diop', 'Awa Diop', ''];
  for (const value of untouched) {
    check(`« ${value} » n’est pas transforme`,
      normalizeLoginIdentifier(value, '+237') === value.trim(),
      String(normalizeLoginIdentifier(value, '+237')));
  }
  // Sans indicatif resolu, le numero part tel quel : exactement comme avant.
  check('sans indicatif, rien n’est devine',
    normalizeLoginIdentifier('655123456', null) === '655123456');
});

scenario('La connexion passe bien par le module partage', (check) => {
  const api = code('src/features/auth/auth.api.ts');
  check('auth.api.ts importe la normalisation',
    /normalizeLoginIdentifier/.test(api) && api.includes("from '@/features/auth/phone'"));
  check('l’identifiant de connexion y passe',
    /identifier: normalizeLoginIdentifier\(/.test(api));
  check('l’indicatif vient du magasin de pays, lu hors React',
    /useCountryStore\.getState\(\)\.countryConfiguration\?\.callingCode/.test(api));
  // Le `.trim()` nu a disparu : c'etait lui qui laissait passer le numero local.
  check('plus de trim() nu sur l’identifiant',
    !/identifier: credentials\.email\.trim\(\)/.test(api));
});

runAll();
