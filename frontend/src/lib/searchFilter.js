const ACCENTS = /[\u0300-\u036f]/g;

const fold = (text) => String(text ?? '').normalize('NFD').replace(ACCENTS, '').toLowerCase().trim();

/** Keep the items where any text from fieldsOf(item) contains the query, ignoring case and accents. */
export function filterByQuery(items, query, fieldsOf) {
  const needle = fold(query);
  if (!needle) return items;
  return items.filter(item => fieldsOf(item).some(field => fold(field).includes(needle)));
}
