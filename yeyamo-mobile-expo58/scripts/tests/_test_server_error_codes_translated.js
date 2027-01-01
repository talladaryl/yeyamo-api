'use strict';
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');
const { scenario, runAll } = createRunner('ServerErrorCodes');
const { SERVER_ERROR_CODES } = require('../../src/services/api/server-error-codes.ts');
const { ADDITIONAL_TRANSLATED_CODES, normalizeApiError, getUserMessage } = require('../../src/services/api/errors.ts');
const { useLanguageStore } = require('../../src/features/language/language.store.ts');
const { FR, EN } = require('./_i18n_phrase');

function emittedCodes() {
  const root = path.resolve(__dirname, '../../..');
  const codes = new Set();
  function walk(dir) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      const file = path.join(dir, entry.name);
      if (entry.isDirectory()) walk(file);
      else if (entry.name.endsWith('.java')) {
        const src = fs.readFileSync(file, 'utf8').replace(/\/\*[\s\S]*?\*\/|^\s*\/\/.*$/gm, '');
        for (const m of src.matchAll(/(?:new\s+[\w.]+(?:Exception|Problem|ErrorResponse)|\b(?:problem|errorResponse|body|error|failure|fail|withCode|setCode|errorCode))\s*\(\s*(?:(?:HttpStatus\.\w+|\d{3})\s*,\s*)?"([A-Z][A-Z0-9_]{2,})"|"(?:code|errorCode)"\s*,\s*"([A-Z][A-Z0-9_]{2,})"/g)) codes.add(m[1] === 'AGGREGATOR_' ? 'AGGREGATOR_ERROR' : m[1] || m[2]);
      }
    }
  }
  for (const name of fs.readdirSync(root).filter(n => /-service$|-starter$|gateway$/.test(n))) {
    const dir = path.join(root, name, 'src/main/java');
    if (fs.existsSync(dir)) walk(dir);
  }
  return codes;
}

const java = emittedCodes();
const codes = new Set([...SERVER_ERROR_CODES, ...ADDITIONAL_TRANSLATED_CODES, ...java,
  'EVENT_PLACE_NOT_OWNED', 'EVENT_PLACE_NOT_PUBLISHED', 'EVENT_PLACE_SUSPENDED',
  'RECOMMENDATIONS_UNAVAILABLE', 'INVALID_CATALOG_OPERATION', 'CONCURRENT_UPDATE', 'RESOURCE_CONFLICT']);
console.log(java.size, 'Java,', codes.size, 'total');
scenario('Les codes Java sont couverts', check => {
  const known = new Set([...SERVER_ERROR_CODES, ...ADDITIONAL_TRANSLATED_CODES]);
  check('services lus', java.size > 100);
  const missing = [...codes].filter(code => !known.has(code));
  check('contrat', !missing.length, missing.join(', '));
});
scenario('Chaque code est résolu dans les deux langues', check => {
  for (const [language, dict] of [['fr', FR], ['en', EN]]) {
    useLanguageStore.setState({language});
    const bad = [...codes].filter(code => {
      const expected = dict.errors.server?.[code]?.replace('{minimum}', '100 FCFA');
      return !expected?.trim() || normalizeApiError({isAxiosError:true,response:{status:409,data:{code}}}).message !== expected;
    });
    check(language, !bad.length, String(bad.length));
  }
});
scenario('Une erreur conservée suit la langue, sans exposer le message brut', check => {
  useLanguageStore.setState({language:'fr'});
  const offline = normalizeApiError({isAxiosError:true, code:'ERR_NETWORK'});
  const before = getUserMessage(offline);
  useLanguageStore.setState({language:'en'});
  check('réseau', getUserMessage(offline) !== before && /network|connection/i.test(getUserMessage(offline)));
  check('code inconnu', !getUserMessage({code:'UNKNOWN_TEST', message:'raw'}).includes('raw'));
  useLanguageStore.setState({language:'fr'});
});
runAll();
