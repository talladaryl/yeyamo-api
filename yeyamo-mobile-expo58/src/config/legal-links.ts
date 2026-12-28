/**
 * Les adresses publiques exigees par Google Play (R2 lot C).
 *
 * <p>Google Play demande une politique de confidentialite **accessible par URL**, et une
 * page de suppression de compte accessible **sans installer l'application**. Les ecrans
 * internes du mobile ne suffisent pas : un examinateur, ou une personne qui a desinstalle
 * l'application, doit pouvoir les atteindre depuis un navigateur.</p>
 *
 * <p>Les deux pages sont servies par `yeyamo-admin`, qui sert tout `yeyamo.com`. Les
 * adresses sont ecrites ici, en un seul endroit, plutot que repetees dans chaque ecran :
 * une adresse qui change ne doit pas obliger a fouiller.</p>
 *
 * <p>L'adresse de contact est `support@yeyamo.com` partout. L'adresse d'administration
 * n'apparait sur aucune page ni dans aucun ecran public.</p>
 */

/** La racine du site public. */
export const SITE_URL = 'https://yeyamo.com';

/** La politique de confidentialite, telle que declaree dans la Play Console. */
export const PRIVACY_POLICY_URL = `${SITE_URL}/confidentialite`;

/** La page de suppression de compte, exigee par Google Play depuis 2023. */
export const ACCOUNT_DELETION_URL = `${SITE_URL}/suppression-compte`;

/**
 * Les conditions d'utilisation (AP 4.1).
 *
 * <p>Google Play les demande au meme titre que la politique de confidentialite, et
 * par URL. L'ecran embarque (`app/(profile)/terms.tsx`) reste lisible hors
 * connexion, mais c'est cette page-ci qui fait foi.</p>
 */
export const TERMS_URL = `${SITE_URL}/conditions`;

/** L'adresse de contact, en minuscules. */
export const SUPPORT_EMAIL = 'support@yeyamo.com';

/** `mailto:` pret a ouvrir, avec un objet deja rempli. */
export function supportMailto(subject?: string): string {
  const base = `mailto:${SUPPORT_EMAIL}`;
  return subject ? `${base}?subject=${encodeURIComponent(subject)}` : base;
}
