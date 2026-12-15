import * as Crypto from 'expo-crypto';

/**
 * Un identifiant aleatoire au format UUID v4, utilisable sous Hermes.
 *
 * <p>C5b. `uuid` appelait `crypto.randomUUID()` sans garde. Hermes -- le moteur
 * JavaScript de React Native, dans Expo Go comme dans un build -- n'expose pas
 * l'objet global `crypto` : la premiere generation levait
 * « ReferenceError: Property 'crypto' doesn't exist » et faisait tomber
 * l'ecran. Node, lui, a `crypto` : aucun harnais ne pouvait le voir.</p>
 *
 * <p>`expo-crypto` est deja une dependance du projet (58.0.8) et fait partie du
 * client Expo Go : son `randomUUID()` est natif, donc reellement aleatoire, et
 * n'ajoute aucun paquet. Aucune raison d'installer
 * `react-native-get-random-values`.</p>
 *
 * <p>Si cet appel natif echoue malgre tout, le repli reprend la methode que les
 * cles d'idempotence emploient depuis R1 (`createIdempotencyKey`,
 * `services/api/contracts.ts`) : `Math.random()`, disponible partout. Sa
 * qualite suffit a l'usage -- distinguer deux requetes d'un meme telephone --
 * et aucun secret, aucun jeton de securite n'est tire d'ici.</p>
 */
const UUID_V4 =
  /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

export function randomUuid(): string {
  try {
    const value = Crypto.randomUUID();
    if (typeof value === 'string' && UUID_V4.test(value)) return value;
  } catch {
    // Module natif indisponible : on retombe sur la methode deja en service.
  }
  return pseudoRandomUuid();
}

/** Vrai quand la valeur a la forme exacte d'un UUID v4 (8-4-4-4-12, minuscule). */
export function isUuidV4(value: string): boolean {
  return UUID_V4.test(value);
}

const HEX = '0123456789abcdef';

/**
 * Un UUID v4 bien forme, tire de `Math.random()`.
 *
 * <p>Les positions fixes du format sont respectees : le tiret aux rangs 8, 13,
 * 18 et 23, le chiffre de version `4` au rang 14, et la variante `8`, `9`, `a`
 * ou `b` au rang 19. Un serveur qui valide le format accepte donc cette valeur
 * comme n'importe quelle autre.</p>
 */
function pseudoRandomUuid(): string {
  let out = '';
  for (let index = 0; index < 36; index += 1) {
    if (index === 8 || index === 13 || index === 18 || index === 23) { out += '-'; continue; }
    if (index === 14) { out += '4'; continue; }
    const value = Math.floor(Math.random() * 16);
    out += index === 19 ? HEX[(value & 0x3) | 0x8] : HEX[value];
  }
  return out;
}
