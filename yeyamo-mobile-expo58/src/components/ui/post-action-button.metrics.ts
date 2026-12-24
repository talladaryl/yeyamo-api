/**
 * Les mesures du bouton d'action d'une publication (T2-D 2.1).
 *
 * <p>Dans un module a part, sans React : la regle doit pouvoir etre verifiee par
 * le harnais, qui tourne dans Node et ne sait pas charger un composant.</p>
 */

/** La hauteur DESSINEE du bouton. */
export const POST_ACTION_BUTTON_HEIGHT = 36;

/**
 * La taille minimale de la zone TOUCHABLE.
 *
 * <p>La contrainte d'accessibilite porte sur ce qu'on peut atteindre du doigt,
 * pas sur ce qui est dessine : c'est `hitSlop` qui comble l'ecart, et non une
 * hauteur de 44 qui ferait un bouton deux fois trop present dans le fil.</p>
 */
export const POST_ACTION_MIN_TOUCH_SIZE = 44;

/** La taille d'icone, Feather, identique sur toutes les surfaces. */
export const POST_ACTION_ICON_SIZE = 16;

/** Le debord vertical qui porte la hauteur dessinee a la cible demandee. */
export function postActionVerticalSlop(): number {
  return Math.max(0, (POST_ACTION_MIN_TOUCH_SIZE - POST_ACTION_BUTTON_HEIGHT) / 2);
}

/** La hauteur reellement touchable, debord compris. */
export function postActionTouchableHeight(): number {
  return POST_ACTION_BUTTON_HEIGHT + 2 * postActionVerticalSlop();
}
