/**
 * L'écran de scan, hors du groupe partenaire (T2-C 6.3).
 *
 * <p>Le même composant qu'avant, à une route que le garde partenaire ne couvre
 * pas. Il n'est pas dupliqué : la route partenaire existante continue de
 * fonctionner pour le partenaire propriétaire, et cette route-ci sert les membres
 * d'équipe, explorateurs compris. Les deux lisent le même `id` d'événement et
 * appellent le même serveur, qui est seul juge du droit de contrôle.</p>
 */
export { default } from '@/app/(partner-dashboard)/event/[id]/ticket-scans';
