import type { AppLanguage } from '@/features/language/language.mapping';
import { translateIn } from '@/features/language/translate';
import type { Comment } from './types';

/**
 * Le nombre de commentaires affiché par l'application (C6b-2 X2).
 *
 * <p><strong>Définition unique</strong> : le nombre de commentaires visibles,
 * <strong>réponses comprises</strong>, hors commentaires supprimés — exactement
 * ce que la liste montre.</p>
 *
 * <p>C'est déjà la définition du serveur :
 * {@code SpringCommentRepository.countByPostIdAndStatus} compte les commentaires
 * {@code ACTIVE} dont l'auteur n'est pas masqué, sans filtrer {@code parentId},
 * et {@code findByPostIdAndStatusOrderByCreatedAtAsc} liste exactement le même
 * ensemble. Le compte et la liste du serveur sont donc d'accord.</p>
 *
 * <p>Le défaut était côté mobile : la feuille de commentaires affichait
 * {@code roots.length} (`CommentsSheet.tsx:249`), c'est-à-dire les seuls
 * commentaires RACINES. Une publication avec un commentaire et quatre réponses
 * affichait « 1 commentaire » au-dessus d'une liste de cinq.</p>
 */
export function visibleCommentCount(comments: readonly Comment[]): number {
  return comments.length;
}

export function commentCountLabel(count: number, language: AppLanguage = 'fr'): string {
  return Number.isFinite(count) && count > 0
    ? translateIn(language, 'comments.visibleCount', { count })
    : translateIn(language, 'comments.noneVisible');
}
