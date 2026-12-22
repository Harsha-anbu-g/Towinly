const BRACKETED = /\([^)]*\)?/g;
const LEADING_PUNCT = /^[^\p{L}\p{N}\p{Extended_Pictographic}]+/u;
const letters = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter() : null;

// A Tamil letter can be two code points; cutting it in half shows a different sound.
const firstLetter = (word) => (letters
  ? letters.segment(word)[Symbol.iterator]().next().value?.segment
  : [...word][0]);

/** Up to two letters that stand in for a missing photo. */
export const toInitials = (name) =>
  (name || '')
    .replace(BRACKETED, ' ')
    .split(/\s+/)
    .map((word) => firstLetter(word.replace(LEADING_PUNCT, '')))
    .filter(Boolean)
    .slice(0, 2)
    .join('')
    .toUpperCase() || '?';
