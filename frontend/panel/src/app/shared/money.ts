/** An amount as the services send it: a decimal string with two places, never a binary floating-point number. */
export interface Money {
  readonly amount: string;
  readonly currency: string;
}

const THOUSANDS = /\B(?=(\d{3})+(?!\d))/g;

/** Groups the whole part by thousands without turning the amount into a number, so no digit can change. */
export function formatMoney(money: Money): string {
  const [whole, fraction] = money.amount.split('.');
  const grouped = whole.replace(THOUSANDS, ',');
  return `${fraction === undefined ? grouped : `${grouped}.${fraction}`} ${money.currency}`;
}
