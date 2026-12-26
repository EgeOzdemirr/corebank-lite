/** The choice an address or a select names; anything else is no choice. */
export function choiceFrom<T extends string>(
  choices: readonly T[],
  raw: string | undefined,
): T | undefined {
  return choices.find((choice) => choice === raw);
}
