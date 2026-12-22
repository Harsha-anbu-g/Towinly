import { tr } from '../i18n';

/**
 * What to say when a sign-in or password request fails.
 * @param {object} error the rejected axios error
 * @param {string} refusalMessage the words for a 400 or 401, the only answers that mean "wrong details"
 * @returns {string}
 */
export function friendlyAuthError(error, refusalMessage) {
  const res = error?.response;
  if (!res) return tr('Check your connection and try again.');
  if (res.status === 429) return res.data?.message || tr('Too many attempts. Please try again later.');
  if (res.status >= 500) return tr('Something is wrong on our side. Please try again in a minute.');
  if (res.status === 400 || res.status === 401) return refusalMessage;
  return res.data?.message || tr('Something went wrong. Please try again.');
}
