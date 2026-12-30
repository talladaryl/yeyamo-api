/**
 * Ce qu'une carte de « Mes réservations » doit dire, et comment elle le dit.
 *
 * <p><strong>Pourquoi un module à part de la carte.</strong> La carte est un
 * `.tsx`, que le harnais Node ne sait pas charger ; une table d'états figée au
 * niveau du module ne peut donc être vérifiée qu'en lisant le fichier à la
 * recherche de libellés. En sortant les libellés, le montant et la date ici, le
 * harnais exécute le vrai code et compare de vraies chaînes — et la carte ne
 * garde que de la mise en page.</p>
 *
 * <p>Second effet : la table d'états n'a plus besoin des couleurs. Elle rend une
 * TONALITÉ — réussi, en attente, refusé, neutre — que la carte traduit en jetons
 * du thème, qui ne sont en portée que dans le composant. C'est la dette nommée
 * de la carte dans le harnais des jetons, et c'est ce qui la paie.</p>
 */

import { formatDoualaDay, formatDoualaTime } from '@/features/partner-shared/douala-time';

/** Les quatre tonalités d'état, traduites en jetons par la carte. */
export type StatusTone = 'success' | 'warning' | 'danger' | 'neutral';

/**
 * Les sept états, en français accentué.
 *
 * <p>Le défaut que cela ferme : un état inconnu — un huitième ajouté par le
 * serveur avant que l'application ne soit mise à jour — donnait `undefined`,
 * puis la carte tombait en lisant `status.label`. Elle rend maintenant un
 * libellé neutre, jamais le code brut : « CHECKED_IN » ne doit pas arriver sous
 * les yeux de la personne.</p>
 */
const LABELS: Record<string, { label: string; tone: StatusTone }> = {
  confirmed: { label: 'Confirmée', tone: 'success' },
  pending: { label: 'En attente', tone: 'warning' },
  cancelled: { label: 'Annulée', tone: 'danger' },
  completed: { label: 'Terminée', tone: 'neutral' },
  checked_in: { label: 'Arrivée', tone: 'success' },
  no_show: { label: 'Absence constatée', tone: 'danger' },
  cancelled_late: { label: 'Annulée hors délai', tone: 'danger' },
};

const UNKNOWN = { label: 'État inconnu', tone: 'neutral' as StatusTone };

export function reservationStatusLabel(status: string | null | undefined): string {
  return LABELS[String(status ?? '').toLowerCase()]?.label ?? UNKNOWN.label;
}

export function reservationStatusTone(status: string | null | undefined): StatusTone {
  return LABELS[String(status ?? '').toLowerCase()]?.tone ?? UNKNOWN.tone;
}

/**
 * « sam. 2 janv. 2027 à 10 h 00 », à l'heure de Douala.
 *
 * <p>La carte lisait `toLocaleDateString('fr-FR')`, donc le fuseau DU TÉLÉPHONE :
 * la même réservation s'affichait à 10 h 00 à Douala et à 11 h 00 pour un
 * téléphone réglé sur Paris. Les formateurs partagés tiennent le décalage fixe
 * d'`Africa/Douala` et les noms français sans passer par `Intl`.</p>
 */
export function reservationWhen(iso: string | null | undefined): string {
  if (!iso) return 'Date non communiquée';
  const day = formatDoualaDay(iso);
  if (day === '—') return 'Date non communiquée';
  return `${day} à ${formatDoualaTime(iso)}`;
}

/** L'espace insécable des milliers, écrit en clair plutôt que déduit d'une locale. */
const THIN_SPACE = '\u00A0';

/** « 7 500 FCFA », sans dépendre d'`Intl`, absent de certaines versions de Hermes. */
export function formatAmount(amount: number): string {
  const rounded = Math.round(Math.abs(amount));
  return `${String(rounded).replace(/\B(?=(\d{3})+(?!\d))/g, THIN_SPACE)}${THIN_SPACE}FCFA`;
}

/**
 * Ce qui reste à régler à l'arrivée, ou « Gratuit ».
 *
 * <p><strong>Le défaut fermé (preuve P6).</strong> La carte affichait
 * « Total : 0 XAF » pour une offre à 2 500 par personne et trois participants.
 * Ce n'était pas faux : `totalAmount` est ce qui est dû EN LIGNE, et les
 * paiements étant fermés il vaut zéro. Mais c'était illisible. Le serveur porte
 * désormais un champ distinct, le prix unitaire multiplié par la quantité, et
 * c'est lui qu'on annonce.</p>
 *
 * @returns `null` quand le serveur ne donne pas de montant : la carte n'affiche
 *     alors aucune ligne, plutôt qu'un zéro qui serait faux.
 */
export function amountOnSiteLabel(amount: number | null | undefined): string | null {
  if (amount === null || amount === undefined || Number.isNaN(Number(amount))) return null;
  if (Number(amount) <= 0) return 'Gratuit';
  return `${formatAmount(Number(amount))} à régler sur place`;
}

/** « 3 personnes », et « 3 personnes · 1 entrée » dès qu'un contrôle a eu lieu. */
export function partySizeLabel(quantity: number, checkedIn: number | null | undefined): string {
  const people = Math.max(0, Math.round(quantity));
  const base = `${people} ${people > 1 ? 'personnes' : 'personne'}`;
  const entered = Math.max(0, Math.round(Number(checkedIn ?? 0)));
  if (!entered) return base;
  return `${base} · ${entered} ${entered > 1 ? 'entrées' : 'entrée'}`;
}
