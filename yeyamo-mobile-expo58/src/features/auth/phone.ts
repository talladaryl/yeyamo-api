/**
 * La mise au format E.164 d'un numéro de téléphone, pour l'inscription.
 *
 * <p><strong>Pourquoi ce module existe (G0.5).</strong> Le serveur refuse tout
 * numéro qui ne satisfait pas `\+[1-9]\d{1,14}`
 * (`AuthService.validateRegisterRequest:597`, et `@Pattern` sur
 * `RegisterRequest.phone`). Les deux écrans d'inscription ne s'en occupaient pas
 * de la même façon : `(auth)/register.tsx` construisait bien l'indicatif, tandis
 * que `(auth)/register-partner.tsx` envoyait le texte brut saisi. Un numéro
 * local (« 655 12 34 56 »), ou même international mais espacé
 * (« +237 655 123 456 »), partait donc tel quel et revenait en 400
 * `PHONE_INVALID` en sept millisecondes, sans aucune raison journalisée côté
 * serveur. C'est R02.</p>
 *
 * <p>La règle vit ICI, dans un module partagé, pour qu'il n'y ait plus deux
 * façons de la dire. Le harnais vérifie que les deux écrans l'appellent.</p>
 */

/**
 * Le numéro au format E.164, ou `undefined` s'il n'y a rien à envoyer.
 *
 * <p>Les séparateurs — espaces, points, tirets, parenthèses — sont retirés : un
 * numéro espacé est le cas le plus courant, et c'est une mise en forme, pas une
 * donnée. Un numéro déjà préfixé par `+` est conservé tel quel ; sinon
 * l'indicatif du pays est ajouté, après retrait des zéros de tête — « 0655… »
 * s'écrit « +237655… », jamais « +2370655… ».</p>
 *
 * <p>Les doubles zéros de tête de la forme internationale ancienne
 * (« 00237655… ») deviennent un `+`, parce que c'est la même intention.</p>
 *
 * <p><strong>Aucune validation ici.</strong> Cette fonction met en forme ; c'est
 * le serveur qui refuse, et c'est son code que l'écran affiche. Rendre un numéro
 * invalide « valide » en le tronquant serait pire que de le laisser passer.</p>
 */
export function toE164(input: string | null | undefined, callingCode: string | null | undefined): string | undefined {
  if (!input) return undefined;

  /*
   * « (237) 655 12 34 56 » désigne un indicatif, pas un numéro national qui
   * commencerait par 237. On le reconnaît AVANT de retirer les séparateurs :
   * une fois les parenthèses parties, plus rien ne distingue les deux, et le
   * numéro repartait en « +237237… ». C'est la seule forme où la ponctuation
   * porte du sens.
   */
  const parenthesised = /^\s*\(\s*\+?(\d{1,4})\s*\)\s*(.*)$/.exec(input);
  if (parenthesised) {
    const rest = parenthesised[2].replace(/\D/g, '').replace(/^0+/, '');
    return rest ? `+${parenthesised[1]}${rest}` : undefined;
  }

  const cleaned = input.replace(/[\s.\-()]/g, '');
  if (!cleaned) return undefined;

  if (cleaned.startsWith('+')) {
    const digits = cleaned.slice(1).replace(/\D/g, '');
    return digits ? `+${digits}` : undefined;
  }
  if (cleaned.startsWith('00')) {
    const digits = cleaned.slice(2).replace(/\D/g, '');
    return digits ? `+${digits}` : undefined;
  }

  const national = cleaned.replace(/\D/g, '').replace(/^0+/, '');
  if (!national) return undefined;

  const prefix = (callingCode ?? '').replace(/[\s.\-()]/g, '');
  if (!prefix) {
    /*
     * Sans indicatif connu, on ne devine pas : le numéro part tel quel et le
     * serveur dira non, avec son code, que l'écran traduit. Inventer « +237 »
     * ici enverrait un numéro faux dans un autre pays le jour où un second pays
     * s'ouvre.
     */
    return national;
  }
  const digits = prefix.replace(/\D/g, '');
  if (!digits) return national;

  /*
   * Le numéro porte DÉJÀ l'indicatif, sans le « + » : « 237655123456 ». Sans ce
   * contrôle il repartait en « +237237655123456 » — l'indicatif deux fois.
   *
   * <p>Le seuil de huit chiffres restants est ce qui distingue les deux lectures
   * possibles. Un numéro national camerounais fait neuf chiffres : « 237655123456 »
   * (douze) moins l'indicatif (trois) en laisse neuf, donc il portait bien
   * l'indicatif. « 237655123 » (neuf) n'en laisserait que six : c'est alors un
   * numéro national qui commence par 237, et il reçoit le préfixe. Huit est la
   * borne basse des longueurs nationales des pays que nous ouvrons.</p>
   *
   * <p>Un numéro national plus court qui commencerait par l'indicatif reçoit donc
   * le préfixe — c'est le choix prudent : il part en E.164, et c'est le serveur
   * qui dira non, avec son code, plutôt que d'être tronqué ici.</p>
   */
  if (national.startsWith(digits) && national.length - digits.length >= 8) {
    return `+${national}`;
  }
  return `+${digits}${national}`;
}

/**
 * L'identifiant de connexion, mis au format E.164 quand c'est un numéro.
 *
 * <p><strong>Le défaut que cela ferme (G1, point 1).</strong> L'écran de
 * connexion annonce « Email ou numéro de téléphone », et le serveur cherche par
 * {@code findByEmail(...).or(findByPhone(identifier))} sans rien normaliser
 * (`AuthService:222-226`, `CustomUserDetailsService:21-22`). Or l'inscription
 * n'enregistre QUE du E.164 : quelqu'un inscrit avec « +237655123456 » qui tape
 * « 655123456 » ne se trouvait pas, et recevait « Identifiant ou mot de passe
 * invalide » — un message qui accuse son mot de passe alors que c'est son numéro
 * qui n'a pas été reconnu. Pire, le compteur de tentatives échouées est tenu par
 * identifiant : deux orthographes du même numéro comptaient séparément.</p>
 *
 * <p><strong>Ce qui n'est PAS touché.</strong> Une adresse électronique passe
 * telle quelle. La reconnaissance est volontairement prudente : la présence d'un
 * « @ » ou d'une lettre suffit à ne rien transformer. Une chaîne de chiffres purs
 * est seule traitée comme un numéro — un identifiant qui n'en est pas ne peut
 * donc pas être abîmé ici.</p>
 */
export function normalizeLoginIdentifier(
  input: string | null | undefined,
  callingCode: string | null | undefined,
): string {
  const trimmed = (input ?? '').trim();
  if (!trimmed) return trimmed;
  // Une adresse, ou tout ce qui porte une lettre : on ne touche à rien.
  if (trimmed.includes('@') || /[A-Za-z]/.test(trimmed)) return trimmed;
  return toE164(trimmed, callingCode) ?? trimmed;
}
