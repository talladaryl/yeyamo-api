/**
 * Ce que l'organisateur a tapé pour inviter quelqu'un dans son équipe (H2 1.4).
 *
 * <p><strong>Pourquoi cette règle est ici.</strong> Deux écrans invitent dans une
 * équipe — l'étape « Équipe » du parcours de création et le tableau de bord de
 * l'événement — et chacun doit décider, à partir d'une seule saisie, s'il parle
 * d'une adresse e-mail ou d'un « @identifiant ». La règle vit dans ce module, et
 * nulle part ailleurs, pour que les deux écrans ne puissent pas diverger.</p>
 *
 * <p><strong>Ce que la distinction change vraiment.</strong> Le serveur n'a pas
 * le même contrat dans les deux cas : une adresse inconnue donne la même réponse
 * qu'une adresse connue — c'est voulu, sans quoi essayer des adresses en série
 * révélerait qui a un compte YeYamo (T2-D 5.1) — tandis qu'un @identifiant
 * inconnu est dit introuvable, parce qu'il est public. Le message affiché n'est
 * donc pas le même, et cette différence est volontaire.</p>
 */

export type TeamInviteKind = 'EMAIL' | 'HANDLE' | 'UNKNOWN';

export interface TeamInviteTarget {
  kind: TeamInviteKind;
  /** La valeur à envoyer au serveur : sans espaces, et sans le « @ » de tête. */
  value: string;
  /** Vrai quand la saisie peut être envoyée telle quelle. */
  submittable: boolean;
}

/** Au moins trois caractères : un identifiant plus court n'existe pas. */
const MIN_HANDLE = 3;
/** La colonne du serveur accepte 64 caractères. */
const MAX_HANDLE = 64;

/**
 * Un identifiant public : lettres sans accent, chiffres, tiret et tiret bas.
 *
 * <p>Le point est EXCLU, contrairement à une adresse : c'est lui qui départage
 * « jean.dupont » d'un début d'adresse mal tapée, et un identifiant généré par
 * le serveur n'en contient jamais.</p>
 */
const HANDLE = /^[a-z0-9][a-z0-9_-]*$/;

/** Volontairement simple : le serveur valide, l'écran ne fait qu'éviter l'évident. */
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

export function readTeamInvite(input: string): TeamInviteTarget {
  const trimmed = (input ?? '').trim();
  if (!trimmed) return { kind: 'UNKNOWN', value: '', submittable: false };

  if (trimmed.includes('@') && !trimmed.startsWith('@')) {
    const value = trimmed.toLowerCase();
    return { kind: 'EMAIL', value, submittable: EMAIL.test(value) };
  }

  const handle = trimmed.replace(/^@/, '').toLowerCase();
  const valid = handle.length >= MIN_HANDLE && handle.length <= MAX_HANDLE && HANDLE.test(handle);
  return { kind: 'HANDLE', value: handle, submittable: valid };
}

/**
 * Ce qui est dit après une invitation partie, selon ce qui a été saisi.
 *
 * <p>Pour une adresse, le message doit couvrir les DEUX cas sans permettre de les
 * distinguer : le serveur ne dit pas si le compte existe, et l'écran ne doit donc
 * pas le laisser deviner.</p>
 */
export function teamInviteSentMessage(kind: TeamInviteKind): string {
  if (kind === 'HANDLE') {
    return 'Cette personne peut désormais contrôler les billets de cet événement.';
  }
  return "Si cette adresse a déjà un compte YeYamo, l'accès au scan est immédiat. Sinon, la personne rejoindra l'équipe en créant son compte avec cette adresse.";
}

/** L'aide affichée sous le champ, avant toute saisie. */
export const TEAM_INVITE_HELPER =
  'Entrez un @identifiant YeYamo, ou une adresse e-mail si la personne n’a pas encore de compte.';

/** Ce qui est dit quand la saisie ne peut pas être envoyée. */
export function teamInviteHint(target: TeamInviteTarget): string | null {
  if (!target.value || target.submittable) return null;
  if (target.kind === 'EMAIL') return 'Cette adresse e-mail semble incomplète.';
  return 'Un identifiant contient au moins trois caractères : lettres, chiffres, tiret ou tiret bas.';
}
