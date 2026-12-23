import { Redirect } from 'expo-router';

/**
 * T2-A 3.2. L'ancien écran de publication partenaire, devenu une redirection.
 *
 * <p><strong>Deux composants faisaient la même chose.</strong>
 * `(create)/publication` et `(partner)/publication` créaient tous deux une
 * publication, avec le même `useCreatePost` et le même téléversement de média —
 * mais pas les mêmes corrections. Seul le premier a reçu celles de CP 2 : le
 * brouillon conservé, la légende persistée à chaque frappe, l'association
 * rétablie au montage, et l'éditeur de filtre qui rend la photo d'origine quand
 * WebGL n'est pas disponible. Le second est resté à l'état de CP 1, et c'est
 * celui que le menu du profil ouvrait pour un partenaire.</p>
 *
 * <p>Un seul parcours désormais, celui qui fonctionne, partagé par l'explorateur
 * et le partenaire. Les droits continuent de diverger — et uniquement côté
 * serveur : `(create)/_layout` applique `useCreationAccess`, donc un partenaire
 * dont le dossier n'est pas approuvé voit son écran d'état au lieu du
 * formulaire, exactement comme par le bouton « + ».</p>
 *
 * <p>Une redirection plutôt qu'une suppression : un lien profond vers
 * `/(partner)/publication` peut encore exister, dans un raccourci ou une
 * notification, et il doit mener à l'écran qui fonctionne.</p>
 */
export default function PartnerPublicationScreen() {
  return <Redirect href="/(create)/publication" />;
}
