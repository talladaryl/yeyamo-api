import type { AppLanguage } from '@/features/language/language.mapping';
import { formatDecimal } from '@/features/language/format';
import type { CultureRecipeDetails, CultureRecipeIngredient, CultureRecipeStep, RecipeDifficultyCode } from './culture.types';

/*
 * T2b. Le type portait les LIBELLES francais ; il porte desormais le code,
 * et la traduction se fait a l'affichage. Un libelle fige dans un type est un
 * texte qui ne pourra jamais changer de langue.
 */
export type RecipeDifficulty = RecipeDifficultyCode;

export interface RichRecipeIngredient extends CultureRecipeIngredient {
  id?: string;
  group?: string | null;
  optional?: boolean;
  substitution?: string | null;
  quantityValue?: number | null;
}

export interface RichRecipeStep extends CultureRecipeStep {
  id?: string;
  title?: string | null;
  durationMinutes?: number | null;
  temperature?: string | null;
  ingredientIds?: string[];
  equipment?: string[];
  mediaUrl?: string | null;
  mediaType?: 'image' | 'video' | null;
  expectedResult?: string | null;
  tip?: string | null;
  safetyNote?: string | null;
}

/** Optional extension understood by the frontend. Real responses remain valid
 * while the additive backend contract is awaiting approval. */
export interface RichRecipeDetails extends Omit<CultureRecipeDetails, 'ingredients' | 'steps' | 'difficulty' | 'equipment' | 'tips' | 'variants' | 'accompaniments' | 'safetyNotes'> {
  ingredients: RichRecipeIngredient[];
  steps: RichRecipeStep[];
  cookTimeMinutes?: number | null;
  restTimeMinutes?: number | null;
  difficulty?: RecipeDifficulty | null;
  heroMediaId?: string | null;
  videoMediaId?: string | null;
  heroMediaUrl?: string | null;
  videoUrl?: string | null;
  equipment?: string[];
  preparationAhead?: string | null;
  tips?: string[];
  variants?: string[];
  accompaniments?: string[];
  plating?: string | null;
  storage?: string | null;
  reheating?: string | null;
  safetyNotes?: string[];
}

const lines = (value?: string | null) => value?.split(/\r?\n/).map((item) => item.trim()).filter(Boolean) ?? [];

export function adaptRecipeDetails(details: CultureRecipeDetails): RichRecipeDetails {
  return {
    ...details,
    difficulty: details.difficulty ?? null,
    equipment: details.equipment?.map((item) => item.name) ?? [],
    tips: lines(details.tips), variants: lines(details.variants), accompaniments: lines(details.accompaniments), safetyNotes: lines(details.safetyNotes),
    ingredients: details.ingredients.map((item) => ({ ...item, group: item.groupName, substitution: item.substitutionNotes })),
    steps: details.steps.map((step) => ({ ...step, temperature: step.temperatureValue == null ? null : `${step.temperatureValue} °${step.temperatureUnit ?? 'C'}` })),
  };
}

export interface DemoRecipe {
  id: string;
  countryCode: string;
  countryName: string;
  category: string;
  title: string;
  region?: string;
  community?: string;
  summary?: string;
  history?: string;
  origin?: string;
  details: RichRecipeDetails;
}

export function isScalableQuantity(ingredient: RichRecipeIngredient): ingredient is RichRecipeIngredient & { quantityValue: number } {
  return typeof ingredient.quantityValue === 'number' && Number.isFinite(ingredient.quantityValue);
}

/*
 * T2b. La locale etait figee en `'fr-FR'`. La langue devient un parametre, et
 * l'arrondi passe par le formateur maison : `toLocaleString` sous Hermes depend
 * de l'ICU embarque.
 */
export function formatScaledQuantity(ingredient: RichRecipeIngredient, ratio: number, language?: AppLanguage) {
  if (!isScalableQuantity(ingredient)) return ingredient.quantity;
  const scaled = ingredient.quantityValue * ratio;
  return Number.isInteger(scaled) ? String(scaled) : formatDecimal(Math.round(scaled * 100) / 100, language);
}
