const { defineConfig, globalIgnores } = require('eslint/config');
const expoConfig = require('eslint-config-expo/flat');

module.exports = defineConfig([
  // `scripts/tests/*` : les harnais de verification, deplaces la en C2 F5. Le
  // motif `_test*` ne couvrait que la racine -- en configuration a plat, un motif
  // sans barre oblique ne s'applique qu'au premier niveau. Ce sont des scripts
  // Node (`__dirname`, `Buffer`, `require`), jamais embarques par Metro :
  // l'application ne les importe pas.
  //
  // T2a : `scripts/tools/*` rejoint la liste, pour la meme raison exactement.
  // Ce sont des outils de mesure et d'export lances a la main par `node`, et
  // `export-translation-review.js` emploie `__dirname` comme les harnais.
  globalIgnores(['.expo/*', 'dist/*', 'node_modules/*', '_test*',
    'scripts/tests/*', 'scripts/tools/*']),
  expoConfig,
  {
    rules: {
      'react/no-unescaped-entities': 'off',
      // Expo/React Native Animated and imperative native hooks intentionally expose
      // stable mutable handles. These React Compiler checks currently report those
      // supported native patterns as errors; standard Hooks rules remain enabled.
      'react-hooks/refs': 'off',
      'react-hooks/set-state-in-effect': 'off',
      'react-hooks/immutability': 'off',
      'react-hooks/purity': 'off',
      'react-hooks/static-components': 'off',
      'react-hooks/preserve-manual-memoization': 'off',
    },
  },
]);
