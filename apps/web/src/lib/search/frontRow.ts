// The plants at the front of each bench. Alphabetical order opened the guide with whatever starts with an A;
// these are plants many people own, with a photo that shows them well. The rest follows by name.
// Scientific names, because they are the same in every language. Light need decides the bench, not this list.
export const FRONT_ROW: readonly string[] = [
  'Helianthus annuus', 'Lavandula angustifolia', 'Aloe vera', 'Rosa', 'Pelargonium × hortorum', 'Strelitzia reginae',
  'Echinacea purpurea', 'Tropaeolum majus',
  'Monstera deliciosa', 'Pilea peperomioides', 'Phalaenopsis', 'Peperomia argyreia', 'Streptocarpus ionanthus',
  'Hoya carnosa', 'Tradescantia zebrina',
  'Dracaena trifasciata', 'Epipremnum aureum', 'Hydrangea macrophylla', 'Zamioculcas zamiifolia', 'Goeppertia orbifolia',
  'Aquilegia vulgaris', 'Nephrolepis exaltata',
  'Hosta sieboldiana', 'Convallaria majalis'
];

/** Puts the front row first, in the order above, and keeps the order of everything else. */
export function frontRowFirst<T extends { scientificName: string }>(hits: readonly T[]): T[] {
  const place = (hit: T) => {
    const i = FRONT_ROW.indexOf(hit.scientificName);
    return i < 0 ? FRONT_ROW.length : i;
  };
  return hits.toSorted((a, b) => place(a) - place(b));
}
