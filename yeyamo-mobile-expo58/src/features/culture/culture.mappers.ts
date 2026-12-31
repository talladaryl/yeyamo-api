import type { CultureContent, CultureTranslation } from './culture.types';

export function preferredTranslation(translations: CultureTranslation[], preferredLanguageCode?: string | null): CultureTranslation | undefined {
  return translations.find((item) => item.languageCode === preferredLanguageCode) ?? translations[0];
}

export function contentLabel(content: CultureContent): string {
  // T2b : le francais etait fige ici. La mise en minuscules ne depend pas de
  // la langue entre le francais et l'anglais, donc la locale disparait.
  return content.type.replace(/_/g, ' ').toLowerCase();
}
