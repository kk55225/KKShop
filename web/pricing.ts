import type { Item } from "./store";

export const freeShipping = 9900;
export const delivery = (subtotal: number) =>
  subtotal > 0 && subtotal < freeShipping ? 800 : 0;

// The guide returns at most four distinct products. Check every subset, including
// the ones crossing the free-shipping threshold, before comparing their totals.
export function planBundle(items: Item[], limit: number, requiredSid: number) {
  const choices = items.filter((p) => p.stock > 0).slice(0, 4);
  type Plan = {
    items: Item[];
    subtotal: number;
    freight: number;
    total: number;
  };
  let best: Plan | undefined;
  for (let mask = 1; mask < 1 << choices.length; mask++) {
    const chosen = choices.filter((_, i) => mask & (1 << i));
    if (chosen.length < 2 || chosen.length > 3) continue;
    if (requiredSid && !chosen.some((p) => p.sid === requiredSid)) continue;
    const subtotal = chosen.reduce((n, p) => n + p.cents, 0),
      freight = delivery(subtotal),
      total = subtotal + freight;
    if (total > limit) continue;
    if (
      !best ||
      chosen.length > best.items.length ||
      (chosen.length === best.items.length && total < best.total)
    )
      best = { items: chosen, subtotal, freight, total };
  }
  return best;
}
