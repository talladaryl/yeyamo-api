
import { z } from 'zod';

/**
 * La regle du nom affiche.
 *
 * Meme regle, mot pour mot, que `DisplayNameRule` dans auth-service et que
 * `DisplayNames` dans user-service : entre 2 et 50 caracteres apres rognage,
 * au moins une lettre, aucun « @ », et seulement lettres, chiffres, espaces,
 * point, apostrophe et tiret. Le serveur repond `DISPLAY_NAME_INVALID` ; cette
 * copie existe pour le dire avant que la requete ne parte du telephone.
 */
export const DISPLAY_NAME_MIN_LENGTH = 2;
export const DISPLAY_NAME_MAX_LENGTH = 50;
export const DISPLAY_NAME_MESSAGE =
  'Entre 2 et 50 caractères, au moins une lettre, et aucun « @ ».';

export function isValidDisplayName(value: string | null | undefined): boolean {
  const trimmed = (value ?? '').trim();
  if (trimmed.length < DISPLAY_NAME_MIN_LENGTH || trimmed.length > DISPLAY_NAME_MAX_LENGTH) return false;
  if (trimmed.includes('@')) return false;
  if (!/\p{L}/u.test(trimmed)) return false;
  return /^[\p{L}\p{N} .'-]+$/u.test(trimmed);
}

export const displayNameSchema = z
  .string()
  .refine(isValidDisplayName, DISPLAY_NAME_MESSAGE);

export const loginSchema = z.object({
  email: z.string().refine(
    (value) => z.string().email().safeParse(value).success || /^\+?[0-9]{8,15}$/.test(value),
    'Saisissez un email ou un téléphone valide',
  ),
  password: z.string().min(8, 'Password must be at least 8 characters'),
});

export const registerSchema = z
  .object({
    // Le pseudo a ete retire du formulaire : il etait fabrique a partir du nom,
    // jamais montre ailleurs, et `authApi.register` ne l'envoyait pas.
    display_name: displayNameSchema,
    email: z.string().email('Invalid email address'),
    password: z.string().min(12, 'Password must be at least 12 characters'),
    password_confirmation: z.string(),
    city: z.string().optional(),
    phone: z.string().optional(),
    countryCode: z.string().regex(/^[A-Z]{2}$/, 'Choisissez un pays disponible'),
    cityId: z.string().uuid().optional(),
    preferredLanguageCode: z.string().max(10).optional(),
    timezone: z.string().max(50).optional(),
  })
  .refine((data) => data.password === data.password_confirmation, {
    message: 'Passwords do not match',
    path: ['password_confirmation'],
  });

export const partnerRegisterSchema = z
  .object({
    company_name: z.string().min(2, 'Company name must be at least 2 characters'),
    category: z.string().min(1, 'Please select a category'),
    email: z.string().email('Invalid email address'),
    phone: z.string().min(8, 'Please enter a valid phone number'),
    password: z.string().min(12, 'Password must be at least 12 characters'),
    password_confirmation: z.string(),
    accept_terms: z.boolean().refine((val) => val === true, {
      message: 'You must accept the terms and conditions',
    }),
  })
  .refine((data) => data.password === data.password_confirmation, {
    message: 'Passwords do not match',
    path: ['password_confirmation'],
  });

export const verifyCodeSchema = z.object({
  code: z.string().length(6, 'Code must be exactly 6 digits'),
});

export const forgotPasswordSchema = z.object({
  email: z.string().email('Invalid email address'),
});

export type LoginForm = z.infer<typeof loginSchema>;
export type RegisterForm = z.infer<typeof registerSchema>;
export type PartnerRegisterForm = z.infer<typeof partnerRegisterSchema>;
export type VerifyCodeForm = z.infer<typeof verifyCodeSchema>;
export type ForgotPasswordForm = z.infer<typeof forgotPasswordSchema>;
