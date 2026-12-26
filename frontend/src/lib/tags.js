/**
 * The tags with the word typed in the box added, unless it is empty or already there.
 * @param {string[]} tags
 * @param {string} [typed]
 * @returns {string[]}
 */
export function withTyped(tags, typed = '') {
  const tag = typed.trim();
  return !tag || tags.includes(tag) ? tags : [...tags, tag];
}
