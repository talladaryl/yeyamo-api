import { refreshIfPartnerRoleStale, rolesFromToken, tokenHasPartnerRole } from './partner-role.ts';

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

/** Fabrique un jeton d'accès dont seule la charge compte : rien n'est signé ni vérifié. */
function token(roles: string[]): string {
  const payload = Buffer.from(JSON.stringify({ sub: 'owner-1', roles }), 'utf8')
    .toString('base64')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/, '');
  return `header.${payload}.signature`;
}

// `atob` existe dans Hermes mais pas forcement sous node : on le fournit si besoin,
// exactement comme le client HTTP l'utilise (`globalThis.atob`).
if (typeof globalThis.atob !== 'function') {
  globalThis.atob = (value: string) => Buffer.from(value, 'base64').toString('binary');
}

// ---- rolesFromToken ------------------------------------------------------

assert(rolesFromToken(token(['USER', 'PARTNER'])).includes('PARTNER'), 'les roles doivent se lire');
assert(rolesFromToken(null).length === 0, 'un jeton absent ne porte aucun role');
assert(rolesFromToken('pas-un-jeton').length === 0, 'un jeton illisible ne porte aucun role');
assert(rolesFromToken('a.!!!invalide!!!.c').length === 0, 'une charge invalide ne jette pas');

// ---- tokenHasPartnerRole -------------------------------------------------

assert(tokenHasPartnerRole(token(['PARTNER'])), 'PARTNER doit etre reconnu');
assert(tokenHasPartnerRole(token(['ROLE_PARTNER'])), 'ROLE_PARTNER doit etre reconnu aussi');
assert(!tokenHasPartnerRole(token(['USER'])), 'USER seul n est pas PARTNER');

// ---- refreshIfPartnerRoleStale ------------------------------------------

const counted = () => {
  let calls = 0;
  return {
    get calls() { return calls; },
    refresh: async () => { calls += 1; return token(['USER', 'PARTNER']); },
  };
};

// 1. Jeton sans role + statut APPROVED  ->  rafraichissement
{
  const spy = counted();
  const outcome = await refreshIfPartnerRoleStale({
    token: token(['USER']), partnerStatus: 'APPROVED', refresh: spy.refresh,
  });
  assert(outcome === 'refreshed', `attendu refreshed, recu ${outcome}`);
  assert(spy.calls === 1, 'un seul rafraichissement');
}

// 2. Jeton AVEC le role  ->  aucun appel
{
  const spy = counted();
  const outcome = await refreshIfPartnerRoleStale({
    token: token(['USER', 'PARTNER']), partnerStatus: 'APPROVED', refresh: spy.refresh,
  });
  assert(outcome === 'not-needed', `attendu not-needed, recu ${outcome}`);
  assert(spy.calls === 0, 'aucun rafraichissement quand le role est la');
}

// 3. Statut SUBMITTED  ->  aucun appel : le role n'est pas encore du
{
  const spy = counted();
  const outcome = await refreshIfPartnerRoleStale({
    token: token(['USER']), partnerStatus: 'SUBMITTED', refresh: spy.refresh,
  });
  assert(outcome === 'not-needed', `attendu not-needed, recu ${outcome}`);
  assert(spy.calls === 0, 'un dossier soumis n ouvre aucun role');
}

// 4. Statut SUSPENDED  ->  rafraichissement : le role est conserve a la suspension
{
  const spy = counted();
  const outcome = await refreshIfPartnerRoleStale({
    token: token(['USER']), partnerStatus: 'SUSPENDED', refresh: spy.refresh,
  });
  assert(outcome === 'refreshed', `attendu refreshed, recu ${outcome}`);
}

// 5. Aucun jeton  ->  aucun appel
{
  const spy = counted();
  const outcome = await refreshIfPartnerRoleStale({
    token: null, partnerStatus: 'APPROVED', refresh: spy.refresh,
  });
  assert(outcome === 'not-needed', `attendu not-needed, recu ${outcome}`);
  assert(spy.calls === 0, 'sans jeton il n y a rien a rafraichir');
}

// 6. Un echec de rafraichissement ne jette pas : il sera retente au prochain declencheur
{
  const outcome = await refreshIfPartnerRoleStale({
    token: token(['USER']),
    partnerStatus: 'APPROVED',
    refresh: async () => { throw new Error('reseau indisponible'); },
  });
  assert(outcome === 'failed', `attendu failed, recu ${outcome}`);
}

// 7. onRefreshed recoit le nouveau jeton, une seule fois
{
  const seen: string[] = [];
  await refreshIfPartnerRoleStale({
    token: token(['USER']),
    partnerStatus: 'APPROVED',
    refresh: async () => token(['USER', 'PARTNER']),
    onRefreshed: (next) => { seen.push(next); },
  });
  assert(seen.length === 1, 'onRefreshed exactement une fois');
  assert(tokenHasPartnerRole(seen[0]), 'le nouveau jeton porte le role');
}

console.info('partner role refresh (R2-022): PASS');
