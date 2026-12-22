// The plants the guide opens with. By name alone it would open with whatever starts with an A; these are plants many
// people own, and they look different from each other. The rest follows by name.
// Scientific names, because they are the same in every language.
export const FRONT_ROW: readonly string[] = [
  'Monstera deliciosa', 'Dracaena trifasciata', 'Phalaenopsis', 'Pilea peperomioides', 'Strelitzia reginae',
  'Tradescantia zebrina', 'Aloe vera', 'Hydrangea macrophylla', 'Citrus × limon', 'Peperomia argyreia',
  'Lavandula angustifolia', 'Zamioculcas zamiifolia', 'Pelargonium × hortorum', 'Ficus elastica', 'Opuntia microdasys',
  'Helianthus annuus', 'Epipremnum aureum', 'Spathiphyllum wallisii', 'Nephrolepis exaltata', 'Chlorophytum comosum',
  'Rosa', 'Goeppertia orbifolia', 'Curio rowleyanus', 'Tulipa gesneriana', 'Anthurium andraeanum'
];

/** Three plants for the empty start screen, another trio every day: tall, large, hanging or small. */
export const TRIOS: readonly (readonly [string, string, string])[] = [
  ['Dracaena trifasciata', 'Monstera deliciosa', 'Tradescantia zebrina'],
  ['Opuntia microdasys', 'Strelitzia reginae', 'Curio rowleyanus'],
  ['Phalaenopsis', 'Ficus elastica', 'Peperomia argyreia'],
  ['Citrus × limon', 'Hydrangea macrophylla', 'Epipremnum aureum'],
  ['Helianthus annuus', 'Pelargonium × hortorum', 'Aloe vera'],
  ['Zamioculcas zamiifolia', 'Goeppertia orbifolia', 'Schlumbergera truncata'],
  ['Pilea peperomioides', 'Pachira aquatica', 'Echinocactus grusonii']
];

/** Puts the front row first, in the order above, and keeps the order of everything else. */
export function frontRowFirst<T extends { scientificName: string }>(hits: readonly T[]): T[] {
  const place = (hit: T) => {
    const i = FRONT_ROW.indexOf(hit.scientificName);
    return i < 0 ? FRONT_ROW.length : i;
  };
  return hits.toSorted((a, b) => place(a) - place(b));
}
