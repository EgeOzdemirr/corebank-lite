/** Characters of an id shown where the whole one would crowd a table; the whole id is in the title. */
const SHORT_ID_LENGTH = 8;

export function shortId(id: string): string {
  return id.slice(0, SHORT_ID_LENGTH);
}
