// How each plant in the plant database is drawn, by scientific name. A new species needs a line here; until it has
// one, `recipeFor` falls back on a relative (same genus), then on a plain leafy plant.
import type { DrawOptions, Flower, Layer, Leaf, PotDecoration, PotShape, Recipe } from './plant.ts';
import type { PlantLook } from '../userdb/repo.ts';
import type { FlowerShape, LeafPattern, LeafShape } from './shapes.ts';

const G = ['#1F8451', '#17603B', '#2FA866'];
const LIGHT = ['#2FA866', '#4DBB76', '#239158'];
const DARK = ['#17603B', '#1C7A4C', '#124A30'];
const GREY = ['#7FB096', '#6A9E84', '#98C4AB'];
const LIME = ['#8FC043', '#78AB35', '#A9D45C'];
const BLUE = ['#4B8F94', '#3B7A80', '#6AABAE'];
const RED = ['#B5303F', '#8E2233', '#D04A50'];
const WINE = ['#6B2242', '#521833', '#85325A'];
const PALE = '#D8F5C8';
const STEM = '#17603B';
const SOFT = '#4DBB76';
const WOOD = '#8A5A3C';
const PINK = '#F06BA8', ROSE = '#F9B4D3', WHITE = '#FFFFFF', SNOW = '#EDE9FB', YELLOW = '#FFC933', SUN = '#F5A300', ORANGE = '#FF7A29', TOMATO = '#F0442E', CRIMSON = '#C2213F',
  PURPLE = '#7B3FC4', VIOLET = '#A778E8', BLUEBELL = '#4A5FE0', SKY = '#8FA2FF', CREAM = '#FFF3C9', BROWN = '#5A3420', HEART = '#8A4B12';

// Shorthands for the ways of growing that many species share.
const stalks = (shape: LeafShape, colours: string[], pattern: LeafPattern, patternColour: string, o: Partial<Extract<Layer, { grow: 'stalks' }>> = {}): Layer =>
  ({ grow: 'stalks', leaf: [shape, colours, pattern, patternColour], count: 7, height: 170, spread: 52, size: 0.95, stem: STEM, ...o });
const flowers = (f: Flower, count: number, height: number, size: number, spread = 16, stem = STEM): Layer =>
  ({ grow: 'stalks', flower: f, count, height, spread, size, stem });
const branches = (leaf: Leaf, f: Flower | undefined, o: Partial<Extract<Layer, { grow: 'branches' }>> = {}): Layer =>
  ({ grow: 'branches', leaf, ...(f ? { flower: f } : {}), count: 7, height: 180, spread: 42, size: 0.42, per: 6, stem: STEM, ...o });
const blades = (count: number, length: number, width: number, spread: number, arch: number, colours: string[], o: Partial<Extract<Layer, { grow: 'blades' }>> = {}): Layer =>
  ({ grow: 'blades', count, length, width, spread, arch, colours, ...o });
const fronds = (count: number, length: number, spread: number, arch: number, colours: string[], leaflet: number, pairs: number, o: Partial<Extract<Layer, { grow: 'fronds' }>> = {}): Layer =>
  ({ grow: 'fronds', count, length, spread, arch, colours, leaflet, pairs, ...o });
const crown = (leaf: Leaf, back: string, o: Partial<Extract<Layer, { grow: 'crown' }>> = {}): Layer =>
  ({ grow: 'crown', leaf, back, rx: 100, ry: 86, y: 222, count: 42, size: 0.4, ...o });
const trunk = (height: number, width = 14, colour = WOOD, o: Partial<Extract<Layer, { grow: 'trunk' }>> = {}): Layer => ({ grow: 'trunk', height, width, colour, ...o });
const trail = (leaf: Leaf, o: Partial<Extract<Layer, { grow: 'trail' }>> = {}): Layer => ({ grow: 'trail', leaf, count: 7, length: 150, size: 0.42, gap: 22, stem: STEM, ...o });
const climb = (leaf: Leaf, f?: Flower, o: Partial<Extract<Layer, { grow: 'climb' }>> = {}): Layer =>
  ({ grow: 'climb', leaf, ...(f ? { flower: f } : {}), height: 250, size: 0.46, gap: 26, stem: STEM, ...o });
const leaf = (shape: LeafShape, colours: string[], pattern: LeafPattern = 'rib', patternColour?: string): Leaf =>
  patternColour ? [shape, colours, pattern, patternColour] : [shape, colours, pattern];
const fl = (shape: FlowerShape, a: string, b = YELLOW, c = SUN): Flower => [shape, a, b, c];
/** A shrub: a dense crown on the pot, with flowers or fruit in it. */
const shrub = (l: Leaf, back: string, f?: Flower, blooms = 7, bloom = 0.42, o: Partial<Extract<Layer, { grow: 'crown' }>> = {}): Layer[] =>
  [trunk(60, 12), crown(l, back, { y: 196, ...(f ? { flower: f, blooms, bloom } : {}), ...o })];
/** A small tree: a crown high on a trunk. */
const tree = (l: Leaf, back: string, o: Partial<Extract<Layer, { grow: 'crown' }>> = {}, width = 14): Layer[] =>
  [trunk(170, width), crown(l, back, { y: 118, rx: 94, ry: 78, ...o })];

const R: Record<string, Layer | Layer[]> = {
  // Acanthaceae to Apocynaceae
  'Fittonia albivenis': crown(leaf('oval', DARK, 'veins', '#F7A9C4'), '#124A30', { rx: 88, ry: 56, y: 262, count: 34, size: 0.5 }),
  'Hypoestes phyllostachya': branches(leaf('ovate', ['#F28CB5', '#E8709F', '#F6A9C8'], 'spots', '#1F6B45'), undefined, { count: 7, height: 150, size: 0.58, per: 5 }),
  'Delosperma cooperi': trail(leaf('narrow', LIGHT), { flower: fl('daisy', '#E0359A', WHITE), bloom: 0.42, length: 90, gap: 15, size: 0.26, count: 8, pairs: true }),
  Lithops: { grow: 'cactus', kind: 'stones', colour: '#B59A86', dark: '#97A08A', spine: '#6B5647' },
  'Agapanthus praecox': [blades(9, 150, 17, 62, 40, G), flowers(fl('ball', BLUEBELL, SKY, '#6E80F2'), 3, 230, 0.82)],
  'Allium schoenoprasum': [blades(17, 190, 6, 24, 12, G), flowers(fl('ball', '#B06CD9', '#C98FEA', '#9A55C6'), 5, 200, 0.4, 20)],
  'Clivia miniata': [blades(9, 170, 25, 66, 44, DARK, { blunt: true }), flowers(fl('ball', ORANGE, '#FFA25C', YELLOW), 1, 190, 1.05)],
  'Galanthus nivalis': [blades(7, 120, 9, 28, 20, GREY), { grow: 'spray', flower: fl('bell', WHITE, '#3FA66B'), count: 1, height: 150, reach: 95, bloom: 0.62, stem: SOFT, stems: 4 }],
  Hippeastrum: [blades(6, 160, 21, 58, 42, G, { blunt: true }), flowers(fl('lily', '#E0313F', '#C2213F', YELLOW), 2, 230, 1.15, 14, SOFT)],
  'Narcissus pseudonarcissus': [blades(9, 170, 11, 26, 16, GREY), flowers(fl('narcissus', YELLOW, SUN, '#E07B00'), 4, 220, 0.82, 22, SOFT)],
  'Anethum graveolens': [branches(leaf('feather', LIGHT), fl('umbel', '#D9C93A', '#F0E160', YELLOW), { count: 5, height: 235, size: 0.75, per: 5, bloom: 0.5, spread: 26 })],
  'Coriandrum sativum': branches(leaf('scallop', LIGHT), undefined, { count: 9, height: 165, size: 0.5, per: 4, from: 0.55, stem: SOFT }),
  'Levisticum officinale': branches(leaf('pinnate', G), undefined, { count: 7, height: 205, size: 0.85, per: 3, from: 0.45, stem: SOFT }),
  'Petroselinum crispum': [branches(leaf('fig', DARK), undefined, { count: 11, height: 150, size: 0.5, per: 4, from: 0.55, spread: 50 })],
  'Ceropegia woodii': trail(leaf('heart', GREY, 'veins', '#DCEBDD'), { count: 9, length: 175, size: 0.22, gap: 19, pairs: true, stem: '#9A5B78' }),
  'Hoya carnosa': trail(leaf('oval', G, 'rib'), { flower: fl('ball', '#F3B6CF', '#FBDCE8', '#D6476F'), bloom: 0.5, count: 6, size: 0.46, gap: 26 }),
  'Hoya kerrii': stalks('heart2', LIGHT, 'rib', 'rgb(255 255 255/.35)', { count: 1, height: 44, size: 1.7, width: 7 }),
  'Mandevilla sanderi': climb(leaf('oval', DARK), fl('trumpet', '#E8375C', '#C2213F', YELLOW), { blooms: 7, bloom: 0.55 }),
  'Nerium oleander': [branches(leaf('narrow', G), fl('five', PINK, ROSE), { count: 7, height: 225, size: 0.6, per: 8, bloom: 0.6 })],
  'Trachelospermum jasminoides': climb(leaf('oval', DARK), fl('five', WHITE, CREAM), { blooms: 14, bloom: 0.26, size: 0.38, gap: 20 }),
  'Vinca minor': trail(leaf('oval', DARK), { flower: fl('five', '#6C6BE8', WHITE), bloom: 0.42, length: 100, size: 0.32, pairs: true, gap: 20 }),
  'Ilex aquifolium': shrub(leaf('holly', DARK), '#0F3F28', fl('berries', TOMATO, '#FF9D8C', STEM), 7, 0.42, { size: 0.5 }),
  'Ilex crenata': [trunk(140, 13), crown(leaf('oval', DARK, 'plain'), '#124A30', { rx: 74, ry: 72, y: 128, count: 90, size: 0.17 })],

  // Araceae
  'Aglaonema commutatum': stalks('oval', ['#2C7A55', '#236647', '#378A62'], 'splash', '#C9E3C8', { count: 9, height: 165, size: 1.05, spread: 50, stem: PALE, width: 6 }),
  'Alocasia zebrina': stalks('arrow', G, 'veins', '#A9DDB4', { count: 5, height: 215, size: 0.92, spread: 34, stem: '#D3B45C', width: 7 }),
  'Alocasia × amazonica': stalks('arrow', ['#134832', '#1A5C3F', '#0F3A28'], 'veins', '#E8F6E4', { count: 6, height: 190, size: 1.05, spread: 44 }),
  'Anthurium andraeanum': [stalks('heart', G, 'veins', '#5BB583', { count: 6, height: 140, spread: 62, size: 0.8 }), flowers(fl('flamingo', '#E8272F', YELLOW), 3, 210, 0.72, 20)],
  'Caladium bicolor': stalks('arrow', ['#E0476F', '#CF365F', '#EA6A8B'], 'edge', '#2C7A4C', { count: 7, height: 180, spread: 50, size: 0.95 }),
  'Dieffenbachia seguine': [trunk(70, 15, SOFT), stalks('oval', G, 'splash', '#EAF5C9', { count: 8, height: 185, size: 1.12, spread: 48, stem: SOFT, width: 6 })],
  'Epipremnum aureum': trail(leaf('heart', LIGHT, 'splash', '#E4EE8A'), { size: 0.44, gap: 27, stem: SOFT }),
  'Monstera adansonii': trail(leaf('holes', LIGHT), { size: 0.62, gap: 34, stem: SOFT, count: 6 }),
  'Monstera deliciosa': stalks('monstera', G, 'rib', '#6FC394', { count: 8, height: 190, spread: 46, size: 1.05, width: 6 }),
  'Philodendron erubescens': stalks('ovate', ['#174F35', '#1D6142', '#123F2A'], 'stripes', '#F2F6DC', { count: 8, height: 165, spread: 54, size: 0.95, stem: '#A6424C' }),
  'Philodendron hederaceum': trail(leaf('heart', G), { size: 0.42, gap: 26 }),
  'Rhaphidophora tetrasperma': climb(leaf('monstera', LIGHT), undefined, { size: 0.55, gap: 34 }),
  'Scindapsus pictus': trail(leaf('heart', ['#2F7A5E', '#28694F', '#3C8B6D'], 'spots', '#D5E8DC'), { size: 0.46, gap: 27 }),
  'Spathiphyllum wallisii': [blades(11, 170, 30, 58, 42, DARK, { middle: '#2F8F5C' }), flowers(fl('spathe', WHITE, CREAM), 3, 225, 0.72, 20, SOFT)],
  'Syngonium podophyllum': stalks('arrow', ['#7CC08F', '#5DAE78', '#9AD2A8'], 'heart', '#DDF2D8', { count: 9, height: 165, size: 0.72, spread: 54, stem: SOFT }),
  'Thaumatophyllum bipinnatifidum': stalks('selloum', G, 'rib', '#6FC394', { count: 7, height: 185, spread: 58, size: 1.05, width: 6 }),
  'Zamioculcas zamiifolia': fronds(7, 230, 34, 22, DARK, 40, 8, { wide: 13 }),
  'Zantedeschia aethiopica': [stalks('arrow', G, 'rib', '#6FC394', { count: 6, height: 140, spread: 56, size: 0.85 }), flowers(fl('calla', WHITE, YELLOW), 3, 200, 0.72, 20, SOFT)],
  'Fatsia japonica': stalks('palmate', G, 'plain', '#6FC394', { count: 8, height: 190, spread: 58, size: 1.1 }),
  'Hedera helix': trail(leaf('grape', DARK, 'edge', '#DDE8C4'), { size: 0.36, gap: 21, count: 8 }),
  'Heptapleurum arboricola': [trunk(120, 9, WOOD), stalks('fingers', G, 'rib', '#6FC394', { count: 7, height: 110, spread: 80, size: 0.7, y: 190 }), stalks('fingers', DARK, 'rib', '#6FC394', { count: 6, height: 90, spread: 88, size: 0.62, y: 256 })],

  // Palms and Asparagaceae
  'Chamaedorea elegans': fronds(8, 205, 52, 46, LIGHT, 46, 11),
  'Chamaerops humilis': stalks('fan', GREY, 'rib', '#4F8169', { count: 8, height: 170, spread: 66, size: 0.88 }),
  'Dypsis lutescens': fronds(9, 245, 40, 44, LIME, 48, 14),
  'Howea forsteriana': fronds(6, 260, 34, 48, DARK, 66, 11, { wide: 7 }),
  'Phoenix roebelenii': [trunk(105, 24, BROWN), fronds(11, 150, 88, 58, G, 34, 16, { y: 204, wide: 3 })],
  'Rhapis excelsa': stalks('fingers', DARK, 'rib', '#4F9A70', { count: 9, height: 220, spread: 36, size: 0.72, width: 5, stem: '#6B8F4A' }),
  'Trachycarpus fortunei': [trunk(130, 24, BROWN), { grow: 'stalks', leaf: leaf('fan', G, 'rib', '#4F9A70'), count: 10, height: 100, spread: 100, size: 0.8, stem: STEM, y: 182 }],
  'Agave americana': blades(11, 170, 34, 80, 14, BLUE, { edge: '#E8E08A' }),
  'Asparagus setaceus': branches(leaf('feather', LIGHT), undefined, { count: 9, height: 195, size: 0.72, per: 5, spread: 58, stem: SOFT, width: 3 }),
  'Aspidistra elatior': blades(9, 235, 40, 38, 24, DARK, { middle: '#2B7F50' }),
  'Beaucarnea recurvata': [trunk(150, 13, '#A98563', { swell: 46 }), blades(19, 165, 8, 88, 92, LIGHT, { y: 160 })],
  'Chlorophytum comosum': [blades(17, 190, 13, 72, 74, ['#3FA868', '#2F9458'], { middle: '#F4F7DC' })],
  'Convallaria majalis': [blades(4, 190, 52, 30, 14, G), { grow: 'spray', flower: fl('bell', WHITE, SNOW), count: 7, height: 200, reach: 80, bloom: 0.24, stem: SOFT, stems: 2 }],
  'Cordyline australis': [trunk(110, 16), blades(21, 160, 11, 100, 34, ['#8E3A55', '#6E2A44', '#A85270'], { y: 200 })],
  'Cordyline fruticosa': [trunk(70, 10), blades(11, 190, 32, 66, 34, ['#B02B5E', '#7E1F49', '#D24A7C'], { y: 240, edge: '#F07BA6' })],
  'Dracaena angolensis': blades(6, 250, 17, 30, 6, ['#3D7F63', '#2F6B52'], { bands: '#8FC3A6', blunt: true }),
  'Dracaena fragrans': [trunk(110, 17, '#B08A64'), blades(15, 165, 25, 88, 54, G, { y: 200, middle: '#D9E27A' })],
  'Dracaena marginata': [trunk(145, 11, '#A98563'), blades(25, 145, 8, 104, 30, ['#2C7A55', '#8E2F4E', '#1F6B45'], { y: 164 })],
  'Dracaena sanderiana': [{ grow: 'branches', leaf: leaf('lance', LIGHT, 'edge', '#EAF5C9'), count: 5, height: 225, spread: 16, size: 0.6, per: 6, stem: '#6DB35A', width: 11, from: 0.45 }],
  'Dracaena trifasciata': blades(6, 268, 39, 19, 6, ['#17603B'], { edge: '#F2DC5D', bands: '#7DBE8C' }),
  'Hosta sieboldiana': stalks('heart', BLUE, 'long', '#8CC3C0', { count: 11, height: 130, spread: 72, size: 0.92 }),
  'Hyacinthus orientalis': [blades(6, 130, 19, 40, 20, G), { grow: 'centre', flower: fl('panicle', PURPLE, VIOLET, '#C6A5F2'), size: 1.15, y: 70, stem: SOFT }],
  'Muscari armeniacum': [blades(9, 130, 8, 44, 34, G), flowers(fl('spike', BLUEBELL, '#6E80F2', SKY), 5, 120, 0.52, 22, SOFT)],
  'Yucca gigantea': [trunk(135, 26, '#A98563'), blades(17, 165, 21, 92, 16, G, { y: 176 })],
  'Aloe vera': blades(9, 190, 33, 52, -12, ['#5FA98A', '#4C9678', '#74BB9B'], { teeth: '#D8F5C8' }),
  'Haworthiopsis attenuata': blades(13, 118, 23, 76, -14, ['#1F6B45', '#175438'], { bands: '#F4F7EC' }),
  'Hemerocallis fulva': [blades(13, 180, 11, 50, 54, G), flowers(fl('lily', ORANGE, '#E85D1C', YELLOW), 3, 230, 0.8, 24, SOFT)],
  'Kniphofia uvaria': [blades(15, 165, 9, 56, 50, G), flowers(fl('torch', '#F0442E', YELLOW, '#C2331E'), 3, 190, 0.8, 16, SOFT)],
  'Asplenium nidus': blades(11, 200, 42, 56, 26, LIME, { middle: '#5A4A2A' }),

  // Asteraceae
  'Achillea millefolium': [branches(leaf('feather', GREY), fl('umbel', WHITE, SNOW, CREAM), { count: 6, height: 220, size: 0.5, per: 4, spread: 28, bloom: 0.75 })],
  'Argyranthemum frutescens': branches(leaf('feather', LIGHT), fl('daisy', WHITE), { count: 9, height: 190, size: 0.42, per: 6, spread: 50, bloom: 0.62 }),
  'Bellis perennis': [stalks('spoon', LIGHT, 'rib', PALE, { count: 9, height: 40, spread: 82, size: 0.62 }), flowers(fl('daisy', '#FFE3EE', YELLOW), 5, 130, 0.52, 34, SOFT)],
  'Calendula officinalis': branches(leaf('spoon', LIGHT), fl('double', SUN, ORANGE, BROWN), { count: 6, height: 185, size: 0.46, per: 5, bloom: 0.68 }),
  'Chrysanthemum × morifolium': [crown(leaf('oak', G), '#17603B', { rx: 92, ry: 66, y: 250, count: 30, flower: fl('double', '#C25BD0', '#DE8CE6', YELLOW), blooms: 17, bloom: 0.44 })],
  'Cosmos bipinnatus': branches(leaf('feather', LIGHT), fl('daisy', PINK), { count: 7, height: 235, size: 0.46, per: 5, spread: 36, bloom: 0.7, width: 3 }),
  'Curio rowleyanus': trail(leaf('bead', LIGHT, 'plain'), { count: 13, length: 185, size: 0.17, gap: 11, stem: SOFT }),
  Dahlia: branches(leaf('ovate', DARK), fl('double', '#E8375C', '#FF7E94', YELLOW), { count: 5, height: 215, size: 0.55, per: 5, spread: 34, bloom: 0.95 }),
  'Echinacea purpurea': [branches(leaf('lance', G), fl('daisy', '#E0559F', '#C4561A'), { count: 5, height: 225, size: 0.52, per: 4, spread: 26, bloom: 0.82 })],
  'Gerbera jamesonii': [stalks('oak', G, 'rib', '#6FC394', { count: 9, height: 70, spread: 78, size: 0.85 }), flowers(fl('double', '#FF6A3D', '#FF9A6B', BROWN), 3, 210, 0.92, 20, SOFT)],
  'Gynura aurantiaca': branches(leaf('oak', ['#6A3F8F', '#54307A', '#7F56A6'], 'veins', '#B78AD8'), undefined, { count: 7, height: 170, size: 0.66, per: 5, stem: '#6A3F8F' }),
  'Helianthus annuus': [{ grow: 'branches', leaf: leaf('heart', G), flower: fl('daisy', YELLOW, BROWN), count: 1, height: 240, spread: 0, size: 0.62, per: 5, stem: SOFT, width: 9, bloom: 1.55 }],
  'Leucanthemum × superbum': [stalks('spoon', DARK, 'rib', '#6FC394', { count: 9, height: 70, spread: 70, size: 0.66 }), flowers(fl('daisy', WHITE), 5, 215, 0.8, 28)],
  'Osteospermum ecklonis': branches(leaf('oak', GREY), fl('daisy', VIOLET, '#3A2A8C'), { count: 7, height: 170, size: 0.38, per: 5, spread: 48, bloom: 0.7 }),
  'Rudbeckia fulgida': [branches(leaf('lance', DARK), fl('daisy', SUN, BROWN), { count: 7, height: 205, size: 0.5, per: 4, spread: 36, bloom: 0.72 })],
  'Tagetes patula': [crown(leaf('feather', G), '#17603B', { rx: 84, ry: 62, y: 256, count: 30, size: 0.42, flower: fl('double', ORANGE, '#B3301C', YELLOW), blooms: 9, bloom: 0.52 })],
  'Zinnia elegans': branches(leaf('ovate', LIGHT), fl('double', '#F0442E', '#FF8A5C', YELLOW), { count: 5, height: 205, size: 0.5, per: 6, spread: 30, bloom: 0.85 }),

  // Balsaminaceae to Cactaceae
  'Impatiens hawkeri': [crown(leaf('lance', ['#2C6B45', '#4A3A4C', '#24573A'], 'rib', '#C2546A'), '#1D4C33', { rx: 90, ry: 66, y: 250, flower: fl('five', '#FF5A8A', WHITE), blooms: 9, bloom: 0.52 })],
  'Impatiens walleriana': [crown(leaf('ovate', LIGHT), '#239158', { rx: 92, ry: 62, y: 254, size: 0.34, flower: fl('five', '#F0442E', WHITE), blooms: 13, bloom: 0.38 })],
  'Begonia cucullata': [crown(leaf('round', ['#7A3A34', '#4F7A45', '#8F4A40'], 'plain'), '#5A3A2E', { rx: 86, ry: 56, y: 260, size: 0.34, flower: fl('four', ROSE, YELLOW), blooms: 12, bloom: 0.34 })],
  'Begonia maculata': branches(leaf('lance', ['#2C6B4A', '#1F5A3C'], 'spots', WHITE), undefined, { count: 5, height: 235, size: 0.95, per: 4, spread: 34, stem: '#A6424C', width: 5 }),
  'Begonia rex': stalks('heart', ['#8E2F55', '#6E2444', '#A8436B'], 'ring', '#D5E8DC', { count: 9, height: 130, spread: 68, size: 0.9, stem: '#C2546A' }),
  'Carpinus betulus': tree(leaf('oval', LIGHT, 'veins'), '#239158', { rx: 78, ry: 100, y: 138, count: 54, size: 0.36 }),
  'Radermachera sinica': [trunk(90, 9), branches(leaf('pinnate', G), undefined, { count: 7, height: 215, size: 0.8, per: 5, from: 0.35 })],
  'Aechmea fasciata': [blades(11, 165, 32, 76, 46, GREY, { bands: '#DDEBE0', blunt: true }), { grow: 'centre', flower: fl('vase', PINK, '#F9A1C8', PURPLE), size: 0.9, y: 96, stem: '#E08AB0' }],
  'Ananas comosus': [blades(15, 175, 17, 80, 40, GREY), { grow: 'centre', flower: fl('pineapple', '#E89B2C', '#A8621A', '#4C9678'), size: 0.92, y: 84, stem: '#4C9678' }],
  'Guzmania lingulata': [blades(13, 165, 23, 74, 52, LIGHT), { grow: 'centre', flower: fl('vase', '#E8272F', '#FF6A4A', YELLOW), size: 1.1, y: 100, stem: '#C2213F' }],
  Tillandsia: blades(17, 130, 11, 90, 58, GREY),
  'Vriesea splendens': [blades(11, 165, 29, 72, 48, G, { bands: '#5A3A4C', blunt: true }), { grow: 'centre', flower: fl('spike', '#E8272F', '#FF6A4A', YELLOW), size: 1.2, y: 95, stem: '#C2213F' }],
  'Buxus sempervirens': crown(leaf('oval', LIGHT, 'plain'), '#1F8451', { rx: 90, ry: 86, y: 226, count: 130, size: 0.17 }),
  'Pachysandra terminalis': [crown(leaf('spoon', G), '#17603B', { rx: 92, ry: 48, y: 268, count: 34, size: 0.5, flower: fl('spike', WHITE, SNOW, CREAM), blooms: 6, bloom: 0.32 })],
  'Astrophytum myriostigma': { grow: 'cactus', kind: 'star', colour: '#8FA79C', dark: '#6E8A7E', spine: '#F4F7EC' },
  'Cereus repandus': { grow: 'cactus', kind: 'column', colour: '#3F9477', dark: '#2C7560', spine: '#F2E7C4' },
  'Echinocactus grusonii': { grow: 'cactus', kind: 'ball', colour: '#4FA86A', dark: '#2F8650', spine: YELLOW },
  'Epiphyllum oxypetalum': [blades(9, 215, 32, 58, 54, LIGHT, { middle: '#239158', blunt: true }), flowers(fl('double', WHITE, SNOW, YELLOW), 1, 190, 0.95)],
  'Mammillaria elongata': { grow: 'cactus', kind: 'cluster', colour: '#5CA872', dark: '#3E8A56', spine: '#FFE08A' },
  'Opuntia microdasys': { grow: 'cactus', kind: 'paddles', colour: '#5CB06F', dark: '#479A5C', spine: CREAM },
  'Rhipsalis baccifera': trail(leaf('narrow', LIGHT, 'plain'), { count: 13, length: 175, size: 0.34, gap: 17, stem: '#3FA868', flower: fl('berry', WHITE, SNOW), bloom: 0.2 }),
  'Schlumbergera gaertneri': trail(leaf('paddle', G), { count: 9, length: 95, size: 0.32, gap: 17, stem: '#1F8451', flower: fl('star', '#E8272F', YELLOW), bloom: 0.52 }),
  'Schlumbergera truncata': trail(leaf('holly', LIGHT), { count: 9, length: 95, size: 0.32, gap: 17, stem: '#239158', flower: fl('double', '#E0359A', '#F78CC4', WHITE), bloom: 0.46 }),

  // Campanulaceae to Cyperaceae
  'Lobelia erinus': trail(leaf('oval', LIGHT), { count: 11, length: 85, size: 0.2, gap: 13, flower: fl('fan5', BLUEBELL, WHITE), bloom: 0.36 }),
  'Lonicera periclymenum': climb(leaf('oval', G), fl('vase', CREAM, '#F0719A', YELLOW), { blooms: 8, bloom: 0.52, gap: 24 }),
  'Weigela florida': shrub(leaf('ovate', ['#6B3A4A', '#54303E', '#7E4A5A']), '#4A2836', fl('trumpet', '#EE5C97', '#C9356F', CREAM), 13, 0.34),
  Dianthus: [blades(19, 105, 6, 56, 22, GREY), flowers(fl('double', PINK, '#C9356F', WHITE), 5, 200, 0.56, 26, '#6A9E84')],
  'Euonymus fortunei': shrub(leaf('oval', G, 'edge', '#F2E27A'), '#17603B', undefined, 0, 0, { rx: 98, ry: 66, y: 246, size: 0.36, count: 50 }),
  'Euonymus japonicus': shrub(leaf('oval', DARK, 'edge', '#F4F1B8'), '#124A30', undefined, 0, 0, { rx: 74, ry: 104, y: 192, size: 0.38, count: 50 }),
  'Callisia repens': [crown(leaf('ovate', LIGHT, 'plain'), '#239158', { rx: 92, ry: 48, y: 272, count: 90, size: 0.2 }), trail(leaf('ovate', LIGHT, 'plain'), { count: 7, length: 60, size: 0.2, gap: 11, stem: '#A6424C' })],
  'Tradescantia spathacea': blades(15, 170, 27, 74, 12, ['#2C7A55', '#7A2E68', '#236647'], { middle: '#B48AC6' }),
  'Tradescantia zebrina': trail(leaf('ovate', ['#5B2A6E', '#7A3A86', '#4A2060'], 'long', '#CFE3D6'), { count: 7, size: 0.4, gap: 22, stem: '#7A2E68', length: 135 }),
  'Cornus alba': [branches(leaf('ovate', LIGHT, 'edge', '#F4F7DC'), undefined, { count: 9, height: 240, size: 0.4, per: 5, from: 0.4, spread: 34, stem: '#D02F3C', width: 5 })],
  'Crassula ovata': [trunk(80, 24), branches(leaf('spoon', LIGHT, 'edge', '#C95B4A'), undefined, { count: 7, height: 185, size: 0.36, per: 7, spread: 52, stem: WOOD, width: 9, from: 0.4 })],
  'Echeveria elegans': { grow: 'rosette', leaf: leaf('ovate', ['#8FC0B0', '#A8D2C4', '#79AE9D'], 'edge', '#F3B9C6'), size: 0.92, rings: 4 },
  'Hylotelephium spectabile': branches(leaf('spoon', GREY, 'plain'), fl('umbel', '#E0559F', '#F28CC0', '#F9B4D3'), { count: 7, height: 180, size: 0.44, per: 6, spread: 38, bloom: 0.85, width: 6, stem: '#7FB096' }),
  'Kalanchoe blossfeldiana': [crown(leaf('scallop', DARK, 'plain'), '#124A30', { rx: 90, ry: 52, y: 270, count: 22, size: 0.52 }), flowers(fl('umbel', '#F0442E', '#FF8A5C', YELLOW), 5, 165, 0.8, 34, SOFT)],
  'Kalanchoe daigremontiana': branches(leaf('lance', GREY, 'edge', '#B06C84'), undefined, { count: 3, height: 235, size: 0.8, per: 8, spread: 16, stem: '#A67A86', width: 7 }),
  'Kalanchoe tomentosa': branches(leaf('spoon', ['#A9C4B0', '#94B39D', '#BDD3C2'], 'edge', '#7A4A34'), undefined, { count: 5, height: 175, size: 0.48, per: 9, spread: 32, stem: '#94B39D', width: 6 }),
  'Sedum morganianum': trail(leaf('bead', ['#8CC3A6', '#79B495', '#A2D3B8'], 'plain'), { count: 9, length: 175, size: 0.27, gap: 9, stem: '#79B495', pairs: true }),
  'Sempervivum tectorum': { grow: 'rosette', leaf: leaf('ovate', ['#5FA97A', '#4C9668', '#74BB8C'], 'edge', '#8E2F4E'), size: 0.8, rings: 5 },
  'Thuja occidentalis': crown(leaf('feather', LIGHT), '#239158', { shape: 'cone', rx: 78, ry: 134, y: 172, count: 80, size: 0.36 }),
  'Cycas revoluta': [trunk(48, 52, BROWN), fronds(13, 185, 84, 44, DARK, 30, 22, { y: 262, wide: 2.4 })],
  'Cyperus involucratus': stalks('parasol', LIGHT, 'plain', PALE, { count: 9, height: 235, spread: 32, size: 0.62, stem: SOFT }),

  // Ferns, Ericaceae, Euphorbiaceae
  'Dryopteris filix-mas': fronds(9, 225, 54, 42, G, 36, 17, { taper: true }),
  'Polystichum setiferum': fronds(11, 210, 66, 48, DARK, 28, 22, { taper: true, wide: 4 }),
  'Calluna vulgaris': [blades(5, 60, 8, 40, 10, DARK), flowers(fl('spike', '#B0479E', '#D478C4', '#E8A6DC'), 13, 135, 0.92, 44, WOOD)],
  'Erica carnea': [blades(11, 80, 6, 60, 16, G), flowers(fl('spike', '#E0559F', '#F28CC0', WHITE), 11, 100, 0.72, 52, WOOD)],
  'Gaultheria procumbens': [crown(leaf('oval', ['#1F6B45', '#7A3A3A', '#17603B']), '#17492F', { rx: 92, ry: 52, y: 264, count: 34, size: 0.42, flower: fl('berry', '#E8272F', '#FF9D8C'), blooms: 9, bloom: 0.44 })],
  'Pieris japonica': shrub(leaf('lance', ['#1F8451', '#17603B', '#D0503F']), '#124A30', fl('drops', CREAM, WHITE, SNOW), 8, 0.52, { size: 0.46 }),
  Rhododendron: shrub(leaf('oval', DARK), '#124A30', fl('ball', '#C95BC4', '#E08CDC', '#F2B8EE'), 8, 0.62, { size: 0.5 }),
  'Rhododendron japonicum': shrub(leaf('oval', LIGHT), '#239158', fl('star', '#F2542D', YELLOW, SUN), 15, 0.44, { ry: 70, y: 218, size: 0.3 }),
  'Rhododendron simsii': [trunk(110, 12), crown(leaf('oval', DARK, 'plain'), '#124A30', { rx: 88, ry: 66, y: 164, count: 50, size: 0.26, flower: fl('double', '#F06BA8', '#F9A9CC', WHITE), blooms: 14, bloom: 0.44 })],
  'Vaccinium corymbosum': shrub(leaf('oval', LIGHT), '#239158', fl('berries', '#3F4FB8', '#9DA8F0', STEM), 10, 0.46),
  'Codiaeum variegatum': [trunk(80, 10), branches(leaf('lance', ['#D9912B', '#1F6B45', '#C2384B', '#2C7A55'], 'veins', '#F6D94C'), undefined, { count: 7, height: 205, size: 0.8, per: 7, spread: 42, stem: WOOD })],
  'Euphorbia milii': branches(leaf('spoon', LIGHT), fl('four', '#E8375C', YELLOW), { count: 5, height: 215, size: 0.38, per: 7, spread: 36, stem: '#7A5A50', width: 9, bloom: 0.55, from: 0.4 }),
  'Euphorbia pulcherrima': [branches(leaf('ovate', DARK), fl('bracts', '#E0242E', '#F2504A', YELLOW), { count: 5, height: 175, size: 0.6, per: 5, spread: 40, bloom: 1.05 })],
  'Euphorbia trigona': { grow: 'cactus', kind: 'candle', colour: '#2F8F5C', dark: '#8CCBA2', spine: '#4DBB76' },
  'Wisteria sinensis': climb(leaf('pinnate', LIGHT), fl('panicle', '#9A7BE0', '#BBA3F2', '#D6C7FA'), { blooms: 7, bloom: 0.62, hang: true, size: 0.56, gap: 34, stem: WOOD }),
  'Fagus sylvatica': tree(leaf('oval', ['#8E2F45', '#6E2436', '#A8455A']), '#5E1F30', { rx: 88, ry: 94, y: 132, count: 54, size: 0.36 }),
  'Exacum affine': [crown(leaf('ovate', G), '#17603B', { rx: 82, ry: 66, y: 250, count: 44, size: 0.26, flower: fl('five', '#7A5BE8', YELLOW), blooms: 18, bloom: 0.3 })],
  'Geranium sanguineum': [crown(leaf('maple', G), '#17603B', { rx: 96, ry: 56, y: 260, count: 26, size: 0.42, flower: fl('five', '#D93A8C', WHITE), blooms: 9, bloom: 0.44 })],
  'Pelargonium peltatum': trail(leaf('grape', LIGHT), { count: 7, length: 110, size: 0.36, gap: 21, flower: fl('ball', '#F0506E', '#FF8FA3', '#D93450'), bloom: 0.46 }),
  'Pelargonium × hortorum': [stalks('scallop', G, 'ring', '#7A4A34', { count: 9, height: 130, spread: 68, size: 0.72, stem: SOFT }), flowers(fl('ball', '#E8272F', '#FF6A5C', '#C2213F'), 3, 215, 0.72, 24, SOFT)],
  'Aeschynanthus radicans': trail(leaf('oval', DARK), { count: 7, size: 0.32, gap: 18, pairs: true, flower: fl('tube', '#E8272F', '#5A1F33'), bloom: 0.5 }),
  'Sinningia speciosa': [stalks('oval', G, 'veins', '#7FCB9C', { count: 7, height: 70, spread: 80, size: 1.05 }), flowers(fl('trumpet', '#7B3FC4', '#5A2A9C', WHITE), 4, 135, 0.92, 34, SOFT)],
  Streptocarpus: [blades(9, 150, 38, 76, 40, LIGHT, { middle: '#5BC587' }), flowers(fl('trumpet', '#8C6BF0', '#5E3FD0', WHITE), 5, 195, 0.52, 30, SOFT)],
  'Streptocarpus ionanthus': [stalks('round', DARK, 'rib', '#4F9A70', { count: 11, height: 74, spread: 86, size: 0.76, stem: '#7A4A5A' }), flowers(fl('five', PURPLE, YELLOW), 7, 118, 0.5, 36, SOFT)],
  'Scaevola aemula': trail(leaf('spoon', LIGHT), { count: 9, length: 110, size: 0.27, gap: 17, flower: fl('fan5', '#7F6BEB', YELLOW), bloom: 0.52 }),
  'Ribes rubrum': shrub(leaf('grape', LIGHT), '#239158', fl('grapes', '#E8272F', '#FF7A6B'), 8, 0.42, { size: 0.42 }),

  // Hydrangeaceae to Lauraceae
  'Hydrangea arborescens': [branches(leaf('ovate', LIGHT), fl('ball', '#F4F6E4', WHITE, '#DDEBC2'), { count: 5, height: 210, size: 0.66, per: 5, spread: 44, bloom: 1.05 })],
  'Hydrangea macrophylla': [branches(leaf('ovate', G), fl('ball', '#5F7BEA', '#8FA2FF', '#B9C5FF'), { count: 5, height: 185, size: 0.72, per: 5, spread: 48, bloom: 1.12 })],
  'Hydrangea paniculata': [branches(leaf('ovate', G), fl('panicle', '#F3E9E4', WHITE, '#F6BFD0'), { count: 5, height: 185, size: 0.62, per: 5, spread: 38, bloom: 0.92 })],
  'Philadelphus coronarius': shrub(leaf('ovate', LIGHT), '#239158', fl('four', WHITE, YELLOW), 16, 0.36),
  'Crocus vernus': [blades(11, 100, 6, 40, 20, G), flowers(fl('cup', PURPLE, VIOLET), 5, 90, 0.92, 24, '#E4DAFA')],
  'Ajuga reptans': [stalks('spoon', ['#5A3A5C', '#3F6B4A', '#6E4A6E'], 'rib', '#A98BB0', { count: 9, height: 40, spread: 84, size: 0.72 }), flowers(fl('spike', '#4A5FE0', '#8FA2FF', '#6E80F2'), 5, 90, 0.72, 30)],
  'Coleus scutellarioides': branches(leaf('ovate', ['#A81F4A', '#C2345E', '#8E1740'], 'edge', '#A9D45C'), undefined, { count: 7, height: 175, size: 0.68, per: 6, spread: 42, stem: '#8E3A55' }),
  'Lavandula angustifolia': [blades(19, 110, 6, 48, 12, GREY), flowers(fl('spike', PURPLE, VIOLET, '#8F5BD6'), 11, 185, 0.42, 34, '#6A9E84')],
  'Lavandula × intermedia': [blades(21, 120, 6, 54, 14, GREY), flowers(fl('spike', '#6B54D6', '#9C8AF0', '#8370E2'), 13, 215, 0.46, 42, '#6A9E84')],
  'Melissa officinalis': branches(leaf('ovate', LIME, 'veins', '#D3EE9A'), undefined, { count: 9, height: 175, size: 0.44, per: 8, spread: 46, stem: '#78AB35' }),
  'Mentha spicata': branches(leaf('ovate', LIGHT, 'veins', '#9ADBB0'), undefined, { count: 9, height: 190, size: 0.42, per: 9, spread: 40, stem: SOFT }),
  'Mentha × piperita': branches(leaf('lance', DARK, 'veins', '#5BB583'), fl('spike', '#B98BE0', '#D3B0F0', '#A06FD0'), { count: 7, height: 180, size: 0.46, per: 9, spread: 38, stem: '#7A3A5C', bloom: 0.36 }),
  'Nepeta × faassenii': [crown(leaf('oval', GREY), '#6A9E84', { rx: 92, ry: 46, y: 272, count: 34, size: 0.28 }), flowers(fl('spike', '#7A6BE8', '#A99CF6', '#8F80F0'), 13, 170, 0.56, 54, '#6A9E84')],
  'Ocimum basilicum': branches(leaf('oval', LIGHT, 'rib'), undefined, { count: 7, height: 165, size: 0.58, per: 8, spread: 38, stem: SOFT }),
  'Origanum vulgare': branches(leaf('oval', G, 'plain'), fl('umbel', '#D98CC8', '#EBB2DE', '#C46FB2'), { count: 9, height: 175, size: 0.26, per: 9, spread: 46, stem: '#8A4B5C', bloom: 0.42 }),
  'Plectranthus verticillatus': trail(leaf('scallop', LIGHT, 'veins', '#A6E0B8'), { size: 0.38, gap: 22, count: 8 }),
  'Salvia nemorosa': [crown(leaf('lance', G), '#17603B', { rx: 86, ry: 46, y: 272, count: 26, size: 0.42 }), flowers(fl('spike', '#5B3FC4', '#8A70E8', '#7255D8'), 11, 175, 0.72, 36)],
  'Salvia officinalis': branches(leaf('oval', GREY, 'veins', '#D5E8DC'), undefined, { count: 9, height: 165, size: 0.5, per: 7, spread: 50, stem: '#6A9E84' }),
  'Salvia rosmarinus': branches(leaf('narrow', DARK), fl('fan5', '#8FA2FF', WHITE), { count: 9, height: 205, size: 0.27, per: 18, spread: 34, stem: WOOD, bloom: 0.24 }),
  'Thymus vulgaris': [crown(leaf('oval', GREY, 'plain'), '#5C8F75', { rx: 96, ry: 48, y: 268, count: 100, size: 0.14, flower: fl('ball', '#D98CC8', '#EBB2DE', '#C46FB2'), blooms: 11, bloom: 0.2 })],
  'Laurus nobilis': [trunk(170, 12), crown(leaf('oval', DARK), '#124A30', { rx: 78, ry: 78, y: 112, count: 56, size: 0.32 })],

  // Liliaceae to Marantaceae
  Lilium: [{ grow: 'branches', leaf: leaf('narrow', G), flower: fl('lily', '#F9A9CC', PINK, '#B0441F'), count: 3, height: 235, spread: 20, size: 0.5, per: 9, stem: STEM, width: 5, bloom: 1.05 }],
  'Tulipa gesneriana': [blades(5, 165, 32, 32, 16, GREY), flowers(fl('tulip', '#E8375C', '#FF6A7E'), 3, 220, 0.88, 14, SOFT)],
  'Magnolia stellata': [trunk(60, 12), { grow: 'branches', leaf: leaf('spoon', LIGHT), flower: fl('double', WHITE, '#FCE4EE', YELLOW), count: 7, height: 235, spread: 50, size: 0.3, per: 4, stem: WOOD, width: 6, bloom: 0.72, from: 0.5 }],
  'Hibiscus rosa-sinensis': shrub(leaf('ovate', DARK), '#124A30', fl('hibiscus', '#F0344E', '#A8122E', YELLOW), 5, 0.78, { size: 0.46 }),
  'Hibiscus syriacus': shrub(leaf('grape', G), '#17603B', fl('hibiscus', '#A993F2', '#B0245C', CREAM), 8, 0.56, { rx: 84, ry: 106, y: 176, size: 0.38 }),
  'Pachira aquatica': [trunk(140, 30, '#A98563', { braid: '#8A6A4C' }), { grow: 'stalks', leaf: leaf('fingers', LIGHT, 'rib', '#8ED9A8'), count: 10, height: 120, spread: 88, size: 0.78, stem: SOFT, y: 172 }],
  'Ctenanthe burle-marxii': stalks('oval', ['#9CCFA6', '#86C093', '#B3DDBB'], 'stripes', '#1F6B45', { count: 10, height: 175, spread: 48, size: 0.92, stem: '#A6424C' }),
  'Goeppertia crocata': [stalks('oval', ['#3A5A4A', '#2F4D3F', '#476B58'], 'veins', '#7FA08E', { count: 8, height: 130, spread: 62, size: 0.95 }), flowers(fl('tulip', ORANGE, YELLOW), 4, 185, 0.52, 18, '#6E3A44')],
  'Goeppertia insignis': stalks('lance', LIGHT, 'spots', '#17492F', { count: 11, height: 205, spread: 40, size: 1.15, stem: '#7A3A5C' }),
  'Goeppertia makoyana': stalks('oval', ['#CFE8C0', '#BFDDAF', '#DDF0D0'], 'stripes', '#1F6B45', { count: 8, height: 180, spread: 50, size: 1.08, stem: '#7A3A5C' }),
  'Goeppertia orbifolia': stalks('round', ['#5DAE78', '#4C9E68', '#70BD89'], 'stripes', '#D3EED2', { count: 7, height: 170, spread: 54, size: 1.05 }),
  'Goeppertia roseopicta': stalks('round', ['#1F5A3E', '#174A32', '#276B4B'], 'ring', '#F3A9C4', { count: 8, height: 160, spread: 56, size: 0.95, stem: '#7A3A5C' }),
  'Maranta leuconeura': stalks('oval', ['#3F9A5C', '#2F8650', '#54AD70'], 'veins', '#E0354E', { count: 10, height: 120, spread: 76, size: 0.92 }),
  'Stromanthe thalia': stalks('lance', ['#3F9464', '#C24A78', '#2F8052'], 'splash', '#FBE3EA', { count: 10, height: 195, spread: 44, size: 1.12, stem: '#C24A78' }),
  'Medinilla magnifica': [stalks('ovate', DARK, 'veins', '#8CCBA2', { count: 8, height: 135, spread: 66, size: 1.02 }), { grow: 'spray', flower: fl('ball', PINK, ROSE, '#D9437F'), count: 3, height: 235, reach: 120, bloom: 0.52, stem: '#D9437F', stems: 2 }],

  // Moraceae to Orchidaceae
  'Ficus benjamina': [trunk(150, 16, '#A98563', { braid: '#C4A27E' }), crown(leaf('ovate', LIGHT), '#239158', { rx: 98, ry: 88, y: 128, count: 72, size: 0.28 })],
  'Ficus carica': [trunk(80, 14), branches(leaf('fig', G, 'veins'), fl('berry', '#6B3A6E', '#9C6BA0'), { count: 5, height: 225, size: 0.85, per: 4, spread: 44, stem: WOOD, width: 7, bloom: 0.62 })],
  'Ficus elastica': [{ grow: 'branches', leaf: leaf('oval', ['#1D4F3A', '#5A2A33', '#256348'], 'rib', '#C2546A'), count: 3, height: 245, spread: 18, size: 0.95, per: 7, stem: WOOD, width: 7, from: 0.12 }],
  'Ficus lyrata': [trunk(130, 11), { grow: 'branches', leaf: leaf('fiddle', G, 'veins', '#8CCBA2'), count: 3, height: 235, spread: 24, size: 0.95, per: 6, stem: WOOD, width: 6, from: 0.36 }],
  'Ficus microcarpa': [trunk(95, 30, '#B08A64', { swell: 44 }), crown(leaf('oval', DARK), '#124A30', { rx: 88, ry: 62, y: 158, count: 60, size: 0.24 })],
  'Ficus pumila': trail(leaf('heart', LIGHT), { count: 11, length: 130, size: 0.2, gap: 13, stem: WOOD }),
  'Nephrolepis exaltata': fronds(13, 205, 78, 66, LIGHT, 23, 24, { wide: 4.5 }),
  'Bougainvillea glabra': climb(leaf('ovate', LIGHT), fl('bracts', '#D9259A', '#F06BC4', CREAM), { blooms: 17, bloom: 0.38, size: 0.32, gap: 22, stem: WOOD }),
  'Forsythia × intermedia': branches(leaf('lance', LIME), fl('four', YELLOW, SUN), { count: 11, height: 230, size: 0.24, per: 9, spread: 58, stem: WOOD, bloom: 0.48 }),
  'Jasminum nudiflorum': branches(leaf('oval', DARK), fl('star', YELLOW, SUN), { count: 13, height: 205, size: 0.17, per: 11, spread: 74, stem: '#2F7A4E', bloom: 0.42 }),
  'Jasminum polyanthum': climb(leaf('pinnate', DARK), fl('star', WHITE, '#F9B4D3'), { blooms: 15, bloom: 0.3, size: 0.42, gap: 26 }),
  'Ligustrum ovalifolium': shrub(leaf('oval', G), '#17603B', fl('panicle', WHITE, SNOW, CREAM), 7, 0.3, { rx: 86, ry: 108, y: 176, count: 76, size: 0.3 }),
  'Olea europaea': tree(leaf('narrow', GREY), '#6A9E84', { count: 62, size: 0.38, flower: fl('berry', '#4A3A5C', '#8A7AA0'), blooms: 7, bloom: 0.32 }, 18),
  'Syringa vulgaris': shrub(leaf('heart', G), '#17603B', fl('panicle', '#A06FD8', '#C39CEE', '#DCC4F8'), 7, 0.62, { size: 0.42 }),
  Fuchsia: [branches(leaf('ovate', G), undefined, { count: 7, height: 180, size: 0.42, per: 7, spread: 52 }), { grow: 'spray', flower: fl('fuchsia', '#E8375C', PURPLE), count: 4, height: 200, reach: 115, bloom: 0.62, stem: '#A6424C', stems: 2 }],
  'Fuchsia magellanica': [branches(leaf('lance', LIGHT), undefined, { count: 9, height: 215, size: 0.34, per: 9, spread: 54, stem: '#A6424C' }), { grow: 'spray', flower: fl('fuchsia', '#D9213F', '#8A3FC4'), count: 6, height: 235, reach: 110, bloom: 0.42, stem: '#A6424C', stems: 2 }],
  'Matteuccia struthiopteris': fronds(9, 260, 32, 30, LIGHT, 34, 20, { taper: true }),
  Cymbidium: [blades(13, 215, 12, 44, 48, G), { grow: 'spray', flower: fl('moth', '#E9DE7C', '#D6C95C', '#C2384B'), count: 7, height: 235, reach: 70, bloom: 0.52, stem: SOFT, stems: 2 }],
  'Dendrobium nobile': [{ grow: 'branches', leaf: leaf('narrow', LIGHT), flower: fl('moth', '#E9A1E0', '#F6CDF0', PURPLE), count: 5, height: 215, spread: 28, size: 0.5, per: 5, stem: '#8FB84A', width: 9, bloom: 0.62 }],
  'Ludisia discolor': [stalks('oval', ['#4A1F2C', '#3A1722', '#5C2A38'], 'long', '#E08A7A', { count: 9, height: 95, spread: 74, size: 0.85, stem: '#8E3A45' }), flowers(fl('spike', '#F4EFE6', WHITE, YELLOW), 3, 165, 0.66, 14, '#8E3A45')],
  Oncidium: [blades(9, 150, 17, 46, 24, LIGHT), { grow: 'spray', flower: fl('spray', YELLOW, '#C98A1C', '#A8441A'), count: 11, height: 260, reach: 90, bloom: 0.46, stem: SOFT, stems: 2 }],
  Paphiopedilum: [blades(8, 120, 27, 68, 36, G, { blunt: true }), flowers(fl('slipper', '#B7C95A', '#E9EDC4', '#9A3A4C'), 2, 195, 0.95, 12, '#7A3A4C')],
  Phalaenopsis: [blades(4, 125, 42, 78, 40, DARK, { blunt: true, middle: '#2B7F50' }), { grow: 'spray', flower: fl('moth', '#F28CC8', '#F9BFE0', '#B0246E'), count: 7, height: 275, reach: 88, bloom: 0.72, stem: '#5A7A3C', stems: 1 }],
  Vanda: [blades(11, 170, 15, 62, 40, G), { grow: 'spray', flower: fl('moth', '#7A5BE0', '#9C84F0', '#4A2A9C'), count: 6, height: 230, reach: 60, bloom: 0.62, stem: SOFT, stems: 2 }],
  'Oxalis triangularis': [stalks('clover', WINE, 'plain', '#A8568A', { count: 11, height: 165, spread: 60, size: 0.82, stem: '#B07A98', width: 3 }), flowers(fl('five', '#FBDCE8', WHITE), 3, 200, 0.32, 22, '#B07A98')],
  'Paeonia lactiflora': [branches(leaf('trio', DARK), fl('rose', '#F27FB2', '#F9B4D3', YELLOW), { count: 5, height: 195, size: 0.72, per: 4, spread: 40, bloom: 0.98 })],
  'Passiflora caerulea': climb(leaf('palmate', DARK, 'plain'), fl('passion', '#F1F0FF', '#4A3FD0', '#A9D45C'), { blooms: 5, bloom: 0.72, size: 0.46, gap: 28 }),

  // Piperaceae to Primulaceae
  'Peperomia argyreia': stalks('ovate', ['#17603B', '#1C7A4C', '#1F8451'], 'long', '#CDEFC9', { count: 9, height: 150, spread: 60, size: 0.86, stem: '#C2384B' }),
  'Peperomia caperata': [stalks('heart', ['#245A3E', '#1C4A33', '#2F6B4C'], 'veins', '#4F8F6C', { count: 13, height: 100, spread: 78, size: 0.62, stem: '#A6424C' }), flowers(['spike', '#E9E6B0', '#F4F2CC', '#DCD890'], 5, 145, 0.4, 24, '#C98A7A')],
  'Peperomia obtusifolia': branches(leaf('spoon', LIGHT, 'plain'), undefined, { count: 7, height: 145, size: 0.62, per: 5, spread: 50, stem: '#A67A5C', width: 6 }),
  'Peperomia prostrata': trail(leaf('round', DARK, 'ring', '#CDEFC9'), { count: 10, length: 160, size: 0.2, gap: 15, stem: '#A6424C' }),
  'Digitalis purpurea': [stalks('oval', G, 'veins', '#6FC394', { count: 8, height: 50, spread: 80, size: 0.85 }), flowers(fl('bells', '#D9559F', '#F9B4D3', SOFT), 3, 135, 1.05, 14, SOFT)],
  'Cenchrus alopecuroides': [blades(25, 185, 6, 62, 66, LIGHT), flowers(fl('plume', '#C9A98A', '#E4CFB6'), 7, 210, 0.5, 42, '#A9BF6A')],
  'Festuca glauca': blades(33, 150, 5, 76, 28, ['#7FAFC4', '#6497AE', '#9AC4D6']),
  'Hakonechloa macra': blades(23, 190, 12, 80, 82, ['#D3E05A', '#B9CC3E', '#E4EC86']),
  'Miscanthus sinensis': [blades(21, 230, 8, 42, 54, G, { middle: '#D5EBC4' }), flowers(fl('plume', '#E9D9C9', '#C9A9A0'), 5, 235, 0.52, 26, '#B9BF7A')],
  'Phlox paniculata': branches(leaf('lance', G), fl('ball', '#E05BB0', '#F28CCB', '#F9C4E4'), { count: 5, height: 210, size: 0.46, per: 8, spread: 26, bloom: 0.72 }),
  'Phlebodium aureum': stalks('selloum', BLUE, 'rib', '#8CC3C0', { count: 7, height: 155, spread: 60, size: 1.1, stem: '#8A6A3C' }),
  'Platycerium bifurcatum': [stalks('antler', GREY, 'plain', PALE, { count: 7, height: 70, spread: 84, size: 1.4, width: 8, stem: '#7FB096' }), stalks('round', ['#B59A6A', '#A2875A'], 'plain', PALE, { count: 2, height: 10, spread: 40, size: 0.6 })],
  'Cyclamen persicum': [stalks('heart', G, 'ring', '#BFE3C8', { count: 9, height: 70, spread: 82, size: 0.74, stem: '#8E3A55' }), flowers(fl('cyclamen', '#E8418C', '#F47FB2', '#A81F5C'), 6, 165, 0.72, 28, '#A6424C')],
  'Primula vulgaris': [stalks('oval', LIGHT, 'veins', '#A6E0B8', { count: 11, height: 24, spread: 86, size: 0.95 }), flowers(fl('five', '#FFE98A', SUN), 7, 85, 0.6, 42, SOFT)],

  // Pteridaceae to Rutaceae
  'Adiantum raddianum': branches(leaf('heart2', LIGHT, 'plain'), undefined, { count: 13, height: 175, size: 0.2, per: 11, spread: 70, stem: '#3A2A2A', width: 2.5 }),
  'Pteris cretica': stalks('fingers', LIGHT, 'rib', '#E4F6DC', { count: 9, height: 160, spread: 58, size: 0.95, stem: '#A98563', width: 3 }),
  'Anemone × hybrida': [stalks('trio', G, 'rib', '#6FC394', { count: 8, height: 100, spread: 66, size: 0.72 }), flowers(fl('five', '#F6B9D6', YELLOW), 5, 235, 0.66, 26)],
  'Aquilegia vulgaris': [stalks('clover', GREY, 'plain', '#A9CDB8', { count: 8, height: 95, spread: 66, size: 0.66 }), flowers(fl('star', '#6C5BE0', WHITE), 5, 230, 0.66, 26)],
  Clematis: climb(leaf('ovate', G), fl('star', PURPLE, CREAM), { blooms: 8, bloom: 0.72, size: 0.36 }),
  'Helleborus niger': [stalks('fingers', DARK, 'rib', '#4F9A70', { count: 7, height: 80, spread: 78, size: 0.72 }), flowers(fl('five', WHITE, YELLOW), 4, 150, 0.8, 28, SOFT)],
  'Helleborus orientalis': [stalks('fingers', DARK, 'rib', '#4F9A70', { count: 7, height: 95, spread: 76, size: 0.76 }), flowers(fl('five', '#A84A78', '#E9E07A'), 4, 165, 0.76, 30, '#7A4A5C')],
  'Alchemilla mollis': [stalks('scallop', LIGHT, 'veins', '#A6E0B8', { count: 11, height: 110, spread: 76, size: 0.82, stem: SOFT }), flowers(fl('umbel', '#C6D94C', '#DDEB7A', '#B3C738'), 5, 175, 0.62, 32, SOFT)],
  'Fragaria × ananassa': [stalks('trio', G, 'rib', '#6FC394', { count: 9, height: 115, spread: 72, size: 0.76, stem: SOFT }), { grow: 'spray', flower: fl('strawberry', '#E8272F', CREAM, '#2FA866'), count: 2, height: 175, reach: 165, bloom: 0.46, stem: SOFT, stems: 2 }],
  'Malus domestica': tree(leaf('oval', G), '#17603B', { flower: fl('apple', '#E0312E', '#FF9D8C', BROWN), blooms: 8, bloom: 0.42 }),
  'Photinia × fraseri': shrub(leaf('oval', ['#C2303A', '#1F6B45', '#A82531', '#17603B']), '#124A30', undefined, 0, 0, { rx: 86, ry: 108, y: 176, count: 60, size: 0.42 }),
  'Prunus laurocerasus': shrub(leaf('oval', LIGHT), '#1F8451', fl('spike', WHITE, SNOW, CREAM), 5, 0.36, { rx: 90, ry: 108, y: 176, count: 50, size: 0.52 }),
  Rosa: [branches(leaf('pinnate', DARK), fl('rose', '#E8274F', '#FF6A86', YELLOW), { count: 5, height: 210, size: 0.62, per: 5, spread: 36, bloom: 0.72 })],
  'Rubus idaeus': branches(leaf('trio', LIGHT), fl('raspberry', '#E0245C', '#F2608A', '#2FA866'), { count: 7, height: 225, size: 0.56, per: 5, spread: 40, stem: '#A67A5C', bloom: 0.6 }),
  'Spiraea japonica': shrub(leaf('lance', LIME), '#78AB35', fl('umbel', '#E0559F', '#F28CC0', ROSE), 12, 0.42, { rx: 96, ry: 70, y: 238, size: 0.34 }),
  'Gardenia jasminoides': shrub(leaf('oval', DARK), '#124A30', fl('rose', WHITE, CREAM, YELLOW), 7, 0.5, { ry: 72, y: 220, size: 0.42 }),
  'Citrus × limon': tree(leaf('oval', G), '#17603B', { flower: fl('lemon', YELLOW, '#FFE88A'), blooms: 8, bloom: 0.44 }),
  'Citrus × microcarpa': tree(leaf('oval', DARK), '#124A30', { rx: 80, ry: 68, y: 128, size: 0.3, count: 50, flower: fl('berry', ORANGE, '#FFB37A'), blooms: 13, bloom: 0.52 }),
  'Skimmia japonica': shrub(leaf('oval', G), '#17603B', fl('panicle', '#B0303F', '#D9596A', '#F2A0A8'), 9, 0.32, { ry: 68, y: 226, size: 0.44 }),

  // Sapindaceae to Vitaceae
  'Acer palmatum': [trunk(170, 11), crown(leaf('palmate', RED, 'plain'), '#8E2233', { rx: 106, ry: 72, y: 124, count: 44, size: 0.42 })],
  'Astilbe × arendsii': [branches(leaf('pinnate', G), undefined, { count: 7, height: 125, size: 0.66, per: 4, spread: 60 }), flowers(fl('panicle', '#E0457F', '#F27FAA', '#F9B4CF'), 5, 170, 0.72, 26, '#A6424C')],
  'Bergenia cordifolia': [stalks('round', G, 'veins', '#6FC394', { count: 8, height: 70, spread: 80, size: 0.95, stem: '#A6424C', width: 6 }), flowers(fl('ball', PINK, ROSE, '#D9437F'), 3, 180, 0.66, 18, '#A6424C')],
  Heuchera: [stalks('scallop', WINE, 'veins', '#C2668E', { count: 12, height: 105, spread: 78, size: 0.76, stem: '#A6527A' }), flowers(fl('drops', ROSE, WHITE, '#F9D3E4'), 4, 160, 0.72, 20, '#A6527A')],
  'Saxifraga stolonifera': [stalks('scallop', ['#4C8A5C', '#3D774C', '#5C9C6E'], 'veins', '#DCEFD8', { count: 10, height: 70, spread: 80, size: 0.72, stem: '#C2546A' }), flowers(fl('drops', '#F9D3E4', WHITE, ROSE), 3, 145, 0.7, 20, '#C2546A')],
  'Buddleja davidii': branches(leaf('lance', GREY), fl('panicle', PURPLE, VIOLET, '#8F5BD6'), { count: 7, height: 205, size: 0.56, per: 6, spread: 46, stem: '#6A9E84', bloom: 0.66 }),
  'Chaenostoma cordatum': trail(leaf('ovate', LIGHT), { count: 11, length: 105, size: 0.18, gap: 13, flower: fl('five', WHITE, YELLOW), bloom: 0.34 }),
  Calibrachoa: trail(leaf('oval', LIGHT), { count: 11, length: 95, size: 0.22, gap: 15, flower: fl('trumpet', '#F0506E', '#FFB347', YELLOW), bloom: 0.44 }),
  'Capsicum annuum': [branches(leaf('ovate', G), undefined, { count: 7, height: 210, size: 0.52, per: 6, spread: 42, stem: SOFT }), { grow: 'spray', flower: fl('pepper', '#E8272F', '#FF8A7A', '#2FA866'), count: 2, height: 175, reach: 120, bloom: 0.52, stem: SOFT, stems: 2 }],
  'Petunia × atkinsiana': [crown(leaf('oval', LIGHT), '#239158', { rx: 94, ry: 58, y: 258, count: 34, size: 0.32, flower: fl('trumpet', '#8A3FC4', '#5A2394', CREAM), blooms: 9, bloom: 0.58 })],
  'Solanum lycopersicum': [{ grow: 'climb', leaf: leaf('pinnate', G), flower: fl('tomato', '#EE3322', '#FF9D8C', '#17603B'), height: 240, size: 0.62, gap: 34, stem: SOFT, blooms: 6, bloom: 0.42 }],
  'Strelitzia nicolai': [stalks('oval', G, 'rib', '#8CCBA2', { count: 7, height: 245, spread: 32, size: 1.35, width: 8, stem: SOFT })],
  'Strelitzia reginae': [stalks('oval', BLUE, 'rib', '#8CC3C0', { count: 7, height: 185, spread: 44, size: 1.02, width: 6, stem: '#3B7A80' }), flowers(fl('crane', ORANGE, BLUEBELL), 2, 250, 0.82, 10)],
  'Taxus baccata': [crown(leaf('narrow', DARK, 'plain'), '#124A30', { shape: 'cone', rx: 82, ry: 122, y: 184, count: 130, size: 0.24, flower: fl('berry', '#E8272F', '#FF9D8C'), blooms: 8, bloom: 0.26 })],
  'Camellia japonica': shrub(leaf('oval', DARK), '#124A30', fl('rose', '#E8375C', '#FF7E94', YELLOW), 7, 0.54, { rx: 88, ry: 98, y: 186, size: 0.42 }),
  'Tropaeolum majus': [trail(leaf('round', LIGHT, 'plain'), { count: 7, length: 110, size: 0.4, gap: 25, flower: fl('five', ORANGE, '#B3301C'), bloom: 0.5 })],
  'Pilea cadierei': branches(leaf('oval', ['#245F42', '#1C4F36'], 'spots', '#D9EAE0'), undefined, { count: 9, height: 145, size: 0.56, per: 5, spread: 52, stem: SOFT }),
  'Pilea peperomioides': stalks('round', ['#2FA866', '#218A52', '#1C7A4C'], 'plain', PALE, { count: 14, height: 195, spread: 62, size: 0.6, stem: '#B7704F' }),
  'Soleirolia soleirolii': [crown(leaf('bead', LIGHT, 'plain'), '#239158', { rx: 94, ry: 54, y: 276, count: 190, size: 0.12 })],
  'Lantana camara': shrub(leaf('ovate', G, 'veins'), '#17603B', fl('ball', ORANGE, YELLOW, '#F0506E'), 10, 0.42, { ry: 70, y: 226, size: 0.38 }),
  'Verbena bonariensis': [blades(5, 80, 13, 56, 24, G), { grow: 'branches', leaf: leaf('narrow', G), flower: fl('umbel', '#9A5BD6', '#BC8AEC', '#7F40BE'), count: 7, height: 250, spread: 30, size: 0.36, per: 2, stem: STEM, width: 3, bloom: 0.46 }],
  'Viburnum tinus': shrub(leaf('oval', DARK), '#124A30', fl('umbel', '#F9DDE8', WHITE, '#F2B0C6'), 11, 0.46, { size: 0.38 }),
  'Viola × wittrockiana': [crown(leaf('oak', G), '#17603B', { rx: 86, ry: 44, y: 280, count: 24, size: 0.4 }), flowers(fl('pansy', YELLOW, PURPLE, SUN), 6, 110, 0.66, 44, SOFT)],
  'Cissus rhombifolia': trail(leaf('trio', DARK), { count: 7, size: 0.44, gap: 27, stem: '#7A5A40' }),
  'Parthenocissus quinquefolia': climb(leaf('fingers', RED, 'rib', '#F2A07A'), undefined, { size: 0.5, gap: 27, stem: WOOD }),
  'Vitis vinifera': climb(leaf('grape', LIGHT, 'plain'), fl('grapes', '#5A2A78', '#8A56A8'), { size: 0.52, gap: 29, stem: WOOD, blooms: 4, bloom: 0.62, hang: true }),

  // The garden plants of docs/superpowers/specs/2026-12-22-on-device-identification-design.md. Trees first.
  'Prunus serrulata': tree(leaf('ovate', ['#7A9E4A', '#A8683F', '#628A3C']), '#E58DB2', { flower: fl('double', ROSE, '#FCE4EE', PINK), blooms: 26, bloom: 0.34, size: 0.26 }),
  'Cornus kousa': tree(leaf('ovate', G), '#17603B', { flower: fl('star', WHITE, '#A9D45C'), blooms: 13, bloom: 0.42, size: 0.34 }),
  'Liquidambar styraciflua': tree(leaf('maple', ['#E0552B', '#C2303A', '#F0932B'], 'plain'), '#A8352B', { rx: 80, ry: 100, y: 126, count: 58, size: 0.36 }),
  'Magnolia × soulangeana': [trunk(50, 14), { grow: 'branches', leaf: leaf('spoon', LIGHT), flower: fl('tulip', '#D9679F', '#F9D3E4'), count: 11, height: 265, spread: 42, size: 0.26, per: 4, stem: WOOD, width: 6, bloom: 0.8, from: 0.5 }],
  'Magnolia grandiflora': tree(leaf('oval', DARK, 'rib', '#8C6A3C'), '#124A30', { flower: fl('rose', WHITE, CREAM, YELLOW), blooms: 5, bloom: 0.52, size: 0.46 }),
  'Pyrus communis': tree(leaf('oval', G), '#17603B', { flower: fl('lemon', '#B9CC3E', '#E4EC86'), blooms: 8, bloom: 0.44, rx: 82, ry: 92 }),
  'Prunus avium': tree(leaf('ovate', G), '#17603B', { flower: fl('berries', '#C2213F', '#FF9D8C', SOFT), blooms: 9, bloom: 0.44 }),
  'Prunus domestica': tree(leaf('oval', LIGHT), '#239158', { flower: fl('berry', '#5A3A9C', '#9C84D8'), blooms: 11, bloom: 0.48 }),
  'Prunus cerasifera': tree(leaf('ovate', WINE), '#521833', { flower: fl('five', ROSE, PINK), blooms: 17, bloom: 0.26, size: 0.32 }),
  'Acer campestre': tree(leaf('maple', LIME, 'plain'), '#78AB35', { count: 56, size: 0.32 }),
  'Acer platanoides': tree(leaf('maple', DARK, 'plain'), '#124A30', { rx: 96, ry: 88, count: 50, size: 0.4 }),
  'Betula pendula': [trunk(190, 13, '#F4F1EA'), crown(leaf('ovate', LIGHT), '#4DBB76', { rx: 74, ry: 104, y: 122, count: 70, size: 0.2 })],
  'Ginkgo biloba': tree(leaf('heart2', ['#F2C230', '#E0A81C', '#F7D65A'], 'plain'), '#D99A12', { rx: 80, ry: 96, y: 126, count: 64, size: 0.26 }),
  'Platanus × hispanica': [trunk(170, 18, '#B7B08A'), crown(leaf('grape', LIGHT, 'plain'), '#239158', { rx: 112, ry: 52, y: 112, count: 44, size: 0.38 })],
  'Juglans regia': tree(leaf('pinnate', G), '#17603B', { flower: fl('berry', '#8FC043', '#C9E58A'), blooms: 7, bloom: 0.44, size: 0.5, count: 34 }, 18),
  'Robinia pseudoacacia': tree(leaf('pinnate', LIME), '#78AB35', { flower: ['panicle', WHITE, SNOW, CREAM], blooms: 6, bloom: 0.36, size: 0.46, count: 38 }),
  'Catalpa bignonioides': [trunk(180, 14), crown(leaf('heart', LIGHT), '#239158', { rx: 90, ry: 74, y: 112, count: 38, size: 0.44 })],
  'Cydonia oblonga': tree(leaf('oval', GREY), '#6A9E84', { flower: fl('apple', '#F2C230', '#FBE58A', BROWN), blooms: 7, bloom: 0.46 }),
  'Salix babylonica': [trunk(190, 16), crown(leaf('narrow', LIME, 'plain'), '#78AB35', { rx: 92, ry: 54, y: 96, count: 40, size: 0.3, weep: 165 })],

  // Shrubs
  'Cotinus coggygria': shrub(leaf('round', WINE, 'plain'), '#521833', fl('ball', '#E8A3B8', '#F3C4D2', '#D98AA4'), 8, 0.5, { size: 0.36 }),
  'Aucuba japonica': shrub(leaf('oval', G, 'spots', '#F2E27A'), '#17603B', undefined, 0, 0, { size: 0.52 }),
  'Pyracantha coccinea': shrub(leaf('lance', DARK), '#124A30', fl('berries', ORANGE, '#FFC79A', STEM), 15, 0.42, { size: 0.3 }),
  'Berberis aquifolium': [branches(leaf('holly', DARK), fl('vase', YELLOW, '#FFE88A', SUN), { count: 5, height: 205, size: 0.58, per: 7, spread: 40, stem: WOOD, bloom: 0.62 })],
  'Berberis thunbergii': shrub(leaf('spoon', ['#8E2342', '#6E1A34', '#A83A58'], 'plain'), '#5E162C', fl('berry', '#F0442E', '#FF9D8C'), 9, 0.26, { ry: 70, y: 230, count: 90, size: 0.2 }),
  'Ribes sanguineum': shrub(leaf('grape', LIGHT), '#239158', fl('grapes', '#E0457F', '#F9A9CC'), 9, 0.4, { size: 0.36 }),
  'Dasiphora fruticosa': shrub(leaf('trio', GREY, 'plain'), '#6A9E84', fl('five', YELLOW, SUN), 14, 0.36, { ry: 68, y: 234, size: 0.26, count: 60 }),
  'Choisya ternata': shrub(leaf('trio', LIME, 'plain'), '#78AB35', fl('five', WHITE, YELLOW), 13, 0.36, { size: 0.42 }),
  'Viburnum opulus': shrub(leaf('grape', G), '#17603B', fl('ball', WHITE, SNOW, '#DDEBC2'), 9, 0.52, { size: 0.4 }),
  'Hamamelis × intermedia': [{ grow: 'branches', leaf: leaf('feather', ['#F5A300', '#FF7A29', '#FFC933']), count: 9, height: 235, spread: 56, size: 0.24, per: 8, stem: WOOD, width: 5, from: 0.3 }],
  'Corylus avellana': shrub(leaf('round', LIGHT, 'veins'), '#239158', fl('berry', '#B98A5E', '#E0BE96'), 8, 0.4, { rx: 92, ry: 104, y: 180, size: 0.38 }),
  'Prunus lusitanica': shrub(leaf('ovate', DARK, 'rib', '#C2546A'), '#124A30', fl('spike', WHITE, SNOW, CREAM), 7, 0.36, { rx: 80, ry: 108, y: 176, size: 0.42 }),
  'Hypericum calycinum': shrub(leaf('oval', G), '#17603B', fl('fluff', YELLOW, SUN), 9, 0.46, { ry: 54, y: 256, size: 0.36 }),
  'Sambucus nigra': shrub(leaf('pinnate', G), '#17603B', fl('umbel', CREAM, WHITE, SNOW), 9, 0.56, { ry: 98, y: 186, size: 0.5, count: 36 }),
  'Crataegus monogyna': shrub(leaf('fig', G), '#17603B', fl('berry', '#C2213F', '#FF9D8C'), 16, 0.34, { ry: 96, y: 186, size: 0.28, count: 62 }),
  'Veronica speciosa': shrub(leaf('oval', G), '#17603B', fl('spike', PURPLE, VIOLET, '#C6A5F2'), 9, 0.42, { ry: 72, y: 228, size: 0.36 }),
  'Cotoneaster horizontalis': [branches(leaf('oval', DARK, 'plain'), fl('berry', '#E8272F', '#FF9D8C'), { count: 11, height: 175, size: 0.17, per: 13, spread: 82, stem: WOOD, bloom: 0.36 })],
  'Lonicera ligustrina': [crown(leaf('oval', LIME, 'plain'), '#78AB35', { rx: 100, ry: 76, y: 236, count: 130, size: 0.17 })],
  'Chaenomeles japonica': [{ grow: 'branches', leaf: leaf('spoon', LIGHT), flower: fl('five', '#F0442E', YELLOW), count: 9, height: 195, spread: 62, size: 0.24, per: 5, stem: WOOD, width: 5, bloom: 0.52 }],
  'Amelanchier × lamarckii': [trunk(70, 12), { grow: 'branches', leaf: leaf('oval', ['#A8683F', '#7A9E4A', '#C2814F']), flower: fl('star', WHITE, '#F2E27A'), count: 9, height: 245, spread: 48, size: 0.28, per: 5, stem: WOOD, width: 5, bloom: 0.56, from: 0.4 }],
  'Elaeagnus × submacrophylla': shrub(leaf('oval', GREY, 'edge', '#E3EADF'), '#6A9E84', undefined, 0, 0, { rx: 90, ry: 100, y: 184, size: 0.44 }),
  'Hydrangea quercifolia': [branches(leaf('oak', ['#1F8451', '#8E2F45', '#17603B']), fl('panicle', '#F6F1E4', WHITE, CREAM), { count: 5, height: 190, size: 0.8, per: 4, spread: 44, bloom: 0.86 })],
  'Kolkwitzia amabilis': shrub(leaf('ovate', LIGHT), '#239158', fl('trumpet', ROSE, PINK, YELLOW), 18, 0.3, { ry: 98, y: 186, size: 0.28 }),
  'Ceanothus thyrsiflorus': shrub(leaf('oval', DARK), '#124A30', fl('panicle', BLUEBELL, '#6E80F2', SKY), 12, 0.36, { size: 0.28 }),
  'Lavandula stoechas': [blades(19, 105, 6, 52, 12, GREY), flowers(fl('spike', '#6B2F8F', '#9A5BD6', VIOLET), 9, 175, 0.52, 36, '#6A9E84'), flowers(fl('fan5', '#C98FEA', '#6B2F8F'), 9, 232, 0.3, 36, '#6A9E84')],
  'Nandina domestica': [branches(leaf('pinnate', ['#C2303A', '#1F8451', '#E0552B']), fl('grapes', '#E8272F', '#FF7A6B'), { count: 7, height: 235, size: 0.56, per: 5, spread: 32, stem: WOOD, bloom: 0.42 })],
  'Symphoricarpos albus': shrub(leaf('oval', G, 'plain'), '#17603B', fl('berries', WHITE, SNOW, STEM), 14, 0.44, { size: 0.28 }),

  // Conifers
  'Chamaecyparis lawsoniana': crown(leaf('feather', BLUE), '#3B7A80', { shape: 'cone', rx: 72, ry: 134, y: 172, count: 80, size: 0.36 }),
  'Picea abies': [trunk(40, 16), crown(leaf('narrow', G, 'plain'), '#17603B', { shape: 'cone', rx: 96, ry: 124, y: 154, count: 130, size: 0.32 })],
  'Thuja plicata': crown(leaf('feather', G), '#17603B', { shape: 'cone', rx: 88, ry: 136, y: 170, count: 84, size: 0.4 }),
  'Pinus mugo': [branches(leaf('parasol', DARK, 'plain'), undefined, { count: 9, height: 150, size: 0.42, per: 4, spread: 60, stem: WOOD, width: 7, from: 0.45 })],
  'Cupressus × leylandii': crown(leaf('feather', LIME), '#78AB35', { shape: 'cone', rx: 70, ry: 138, y: 168, count: 84, size: 0.34 }),
  'Cupressus sempervirens': crown(leaf('feather', DARK), '#124A30', { shape: 'cone', rx: 38, ry: 142, y: 164, count: 70, size: 0.26 }),
  'Araucaria araucana': [trunk(150, 18, '#8C7A66'), blades(9, 135, 24, 104, 34, DARK, { y: 170, teeth: '#1C7A4C' }), blades(5, 105, 24, 60, 26, G, { y: 112, teeth: '#17603B' })],

  // Climbers and grasses
  'Campsis radicans': climb(leaf('pinnate', G), fl('trumpet', '#F2542D', '#C2331E', YELLOW), { blooms: 7, bloom: 0.62, size: 0.5, gap: 32, stem: WOOD }),
  'Hydrangea petiolaris': climb(leaf('heart', G), fl('umbel', WHITE, SNOW, CREAM), { blooms: 7, bloom: 0.72, size: 0.38, gap: 25, stem: WOOD }),
  'Parthenocissus tricuspidata': climb(leaf('grape', RED), undefined, { size: 0.5, gap: 22, stem: WOOD }),
  'Lonicera japonica': climb(leaf('oval', LIGHT), fl('vase', WHITE, YELLOW, SUN), { blooms: 9, bloom: 0.42, size: 0.4, gap: 23 }),
  'Cortaderia selloana': [blades(27, 185, 7, 72, 80, GREY), flowers(['plume', '#F6EEDC', '#E3D5B8', CREAM], 5, 225, 0.86, 24, '#C9BF8A')],
  'Phyllostachys aurea': [{ grow: 'branches', leaf: leaf('narrow', LIGHT), count: 7, height: 270, spread: 16, size: 0.42, per: 12, stem: '#D9B93C', width: 7, from: 0.3 }],
  'Fargesia murielae': [{ grow: 'branches', leaf: leaf('narrow', G), count: 11, height: 235, spread: 44, size: 0.36, per: 11, stem: '#7FA04A', width: 4, from: 0.35 }],
  'Nassella tenuissima': blades(39, 205, 4, 46, 58, ['#C9C27A', '#B0AE62', '#E3DBA2']),
  'Calamagrostis × acutiflora': [blades(21, 170, 7, 44, 40, G), flowers(['plume', '#D9BE8A', '#B99A62', CREAM], 9, 245, 0.42, 18, '#B9BF7A')],

  // Bulbs
  'Fritillaria imperialis': [{ grow: 'branches', leaf: leaf('narrow', LIGHT), count: 1, height: 170, spread: 0, size: 0.8, per: 8, stem: SOFT, width: 9, from: 0.1 }, { grow: 'spray', flower: fl('bell', ORANGE, '#F2C230'), count: 3, height: 215, reach: 170, bloom: 0.66, stem: SOFT, stems: 2 }, { grow: 'centre', flower: ['vase', '#4DBB76', '#2FA866', '#1F8451'], size: 0.62, y: 200, stem: SOFT }],
  'Fritillaria meleagris': [blades(7, 150, 7, 30, 30, GREY), { grow: 'spray', flower: fl('bell', '#8E3A6E', '#D98AB8'), count: 1, height: 205, reach: 120, bloom: 0.82, stem: '#6A9E84', stems: 4 }],
  'Hyacinthoides hispanica': [blades(9, 150, 14, 50, 46, G), flowers(fl('bells', SKY, '#C6D0FF', SOFT), 3, 95, 0.8, 18, SOFT)],
  'Canna indica': [{ grow: 'branches', leaf: leaf('oval', ['#1F8451', '#5A2A33', '#17603B']), flower: fl('lily', '#F0442E', ORANGE, YELLOW), count: 3, height: 250, spread: 16, size: 0.92, per: 4, stem: STEM, width: 7, bloom: 0.82 }],
  'Crocosmia × crocosmiiflora': [blades(13, 205, 13, 38, 24, LIGHT), { grow: 'spray', flower: fl('star', '#F2542D', YELLOW), count: 7, height: 250, reach: 95, bloom: 0.36, stem: STEM, stems: 2 }],
  'Anemonoides blanda': [stalks('fig', G, 'plain', PALE, { count: 9, height: 70, spread: 78, size: 0.62 }), flowers(fl('daisy', '#6C7BEB', YELLOW), 5, 125, 0.62, 38, SOFT)],
  'Gladiolus × hortulanus': [blades(6, 205, 17, 22, 8, G), flowers(fl('bells', '#F0506E', '#FFC2CC', SOFT), 3, 120, 1.05, 14, SOFT)],
  'Allium hollandicum': [blades(7, 130, 17, 66, 54, GREY), flowers(fl('ball', '#9A4FD0', '#B87CE6', '#7F3AB8'), 3, 240, 0.86, 16, SOFT)],

  // Kitchen garden
  'Solanum tuberosum': branches(leaf('pinnate', G), fl('five', WHITE, YELLOW), { count: 7, height: 185, size: 0.76, per: 5, spread: 46, stem: SOFT, bloom: 0.42 }),
  'Brassica oleracea': [stalks('oak', BLUE, 'rib', '#CFE3E0', { count: 13, height: 150, spread: 66, size: 1.02, stem: '#CFE3D6', width: 6 })],
  'Cucurbita pepo': [stalks('grape', G, 'veins', '#8CCBA2', { count: 9, height: 150, spread: 66, size: 1, stem: SOFT, width: 6 }), flowers(fl('star', SUN, ORANGE), 2, 105, 0.72, 34, SOFT)],
  'Beta vulgaris': stalks('oval', G, 'rib', '#E0355E', { count: 11, height: 145, spread: 48, size: 1.1, stem: '#D9245A', width: 7 }),
  'Ribes uva-crispa': shrub(leaf('grape', G), '#17603B', fl('berry', '#B9CC3E', '#E4EC86'), 13, 0.42, { size: 0.32 }),
  'Ribes nigrum': shrub(leaf('grape', LIGHT), '#239158', fl('berries', '#2A1A3C', '#8A7AA0', STEM), 11, 0.42, { size: 0.4 }),
  'Rheum rhabarbarum': stalks('heart', G, 'veins', '#E0708A', { count: 8, height: 150, spread: 58, size: 1.15, stem: '#D9245A', width: 10 }),
  'Pisum sativum': climb(leaf('oval', LIGHT), fl('paddlepod', '#5CB03C', '#A9D45C'), { blooms: 7, bloom: 0.46, size: 0.36, gap: 22, hang: true, stem: SOFT }),
  'Phaseolus vulgaris': climb(leaf('trio', G), fl('paddlepod', '#3F9A3C', '#8FCB5A'), { blooms: 9, bloom: 0.62, size: 0.46, gap: 27, hang: true, stem: SOFT }),
  'Cucumis sativus': climb(leaf('grape', LIGHT), fl('cucumber', '#2C7A3C', '#8FCB5A'), { blooms: 5, bloom: 0.72, size: 0.5, gap: 28, hang: true, stem: SOFT }),
  'Lactuca sativa': { grow: 'rosette', leaf: leaf('scallop', LIME, 'veins', '#D8F0A2'), size: 1.12, rings: 4 },
  'Daucus carota': [branches(leaf('feather', LIGHT), undefined, { count: 9, height: 195, size: 0.62, per: 5, spread: 40, stem: SOFT }), { grow: 'centre', flower: fl('carrot', '#FF7A29', '#E85D1C'), size: 0.5, y: 12 }],
  'Allium cepa': [blades(9, 215, 11, 26, 10, G), { grow: 'centre', flower: fl('berry', '#D99A4A', '#F2C98A'), size: 1.35, y: -8 }],
  'Rubus fruticosus': climb(leaf('trio', G), fl('raspberry', '#2E1A40', '#5A3A78', SOFT), { blooms: 9, bloom: 0.52, size: 0.44, gap: 28, stem: '#8E3A55' }),
  'Zea mays': [blades(11, 200, 24, 62, 60, G, { middle: '#6FC394' }), { grow: 'centre', flower: ['plume', '#E3C86A', '#C9A23C', CREAM], size: 0.72, y: 185, stem: SOFT }, { grow: 'centre', flower: fl('cob', '#FFC933', '#F5A300'), size: 0.86, y: 70 }],
  'Cynara cardunculus': [stalks('selloum', GREY, 'rib', '#DCEBE0', { count: 9, height: 120, spread: 72, size: 1.1, stem: '#7FB096', width: 6 }), flowers(fl('artichoke', '#6A9E5C', '#8FBF7A', '#A24FD0'), 2, 225, 0.82, 16, '#7FB096')],

  // Perennials
  'Alcea rosea': [stalks('scallop', G, 'veins', '#6FC394', { count: 8, height: 55, spread: 80, size: 0.76 }), { grow: 'branches', leaf: leaf('scallop', G), flower: fl('hibiscus', '#E0457F', '#8E1740', YELLOW), count: 3, height: 255, spread: 14, size: 0.3, per: 3, stem: SOFT, width: 5, bloom: 0.7 }, { grow: 'spray', flower: fl('hibiscus', '#F27FAA', '#8E1740', YELLOW), count: 4, height: 200, reach: 34, bloom: 0.52, stem: SOFT, stems: 2 }],
  'Euphorbia characias': branches(leaf('narrow', BLUE), fl('ball', '#C6D94C', '#E4EC86', '#8E9C2A'), { count: 7, height: 200, size: 0.42, per: 13, spread: 40, stem: '#6AABAE', bloom: 0.72 }),
  'Bistorta amplexicaulis': [stalks('ovate', G, 'rib', '#6FC394', { count: 11, height: 125, spread: 66, size: 0.72 }), flowers(fl('spike', '#D9244F', '#F0506E', '#B0183C'), 9, 215, 0.52, 32)],
  'Oenothera lindheimeri': [branches(leaf('narrow', G), undefined, { count: 9, height: 130, size: 0.32, per: 7, spread: 56 }), { grow: 'spray', flower: fl('four', WHITE, PINK), count: 5, height: 245, reach: 46, bloom: 0.34, stem: '#A6424C', stems: 4 }],
  'Campanula poscharskyana': [crown(leaf('heart', LIGHT, 'plain'), '#239158', { rx: 98, ry: 44, y: 276, count: 44, size: 0.26, flower: fl('star', '#8C7BF0', WHITE), blooms: 17, bloom: 0.32 })],
  'Campanula portenschlagiana': [crown(leaf('scallop', G, 'plain'), '#17603B', { rx: 90, ry: 48, y: 272, count: 40, size: 0.26, flower: fl('trumpet', '#6A4FE0', '#8C7BF0', WHITE), blooms: 17, bloom: 0.32 })],
  'Geranium macrorrhizum': [crown(leaf('maple', LIGHT), '#239158', { rx: 94, ry: 56, y: 260, count: 28, size: 0.46, flower: fl('five', '#F27FB2', '#C2305E'), blooms: 9, bloom: 0.4 })],
  'Salvia yangii': [branches(leaf('narrow', GREY), fl('spike', '#6B6BE0', '#9C9CF2', '#8080EA'), { count: 11, height: 205, size: 0.24, per: 7, spread: 40, stem: '#C9D3C4', bloom: 0.66 })],
  'Salvia microphylla': branches(leaf('oval', LIGHT), fl('fan5', '#E8274F', '#C2213F'), { count: 11, height: 195, size: 0.26, per: 8, spread: 50, stem: '#7A4A5A', bloom: 0.42 }),
  'Lamprocapnos spectabilis': [stalks('trio', LIGHT, 'rib', PALE, { count: 9, height: 125, spread: 68, size: 0.76, stem: SOFT }), { grow: 'spray', flower: fl('heartdrop', '#E8418C', WHITE), count: 6, height: 235, reach: 125, bloom: 0.42, stem: '#A6424C', stems: 2 }],
  'Stachys byzantina': [stalks('oval', ['#B4CCBC', '#9FBBA9', '#C8DBCE'], 'rib', '#E3EDE6', { count: 13, height: 75, spread: 82, size: 0.92, stem: '#9FBBA9' }), flowers(fl('spike', '#B4CCBC', '#C98FEA', '#C8DBCE'), 3, 160, 0.8, 16, '#9FBBA9')],
  'Iberis sempervirens': [crown(leaf('narrow', DARK), '#124A30', { rx: 96, ry: 44, y: 276, count: 44, size: 0.24, flower: fl('ball', WHITE, SNOW, CREAM), blooms: 13, bloom: 0.34 })],
  'Brunnera macrophylla': [stalks('heart', ['#A9C4B8', '#8FB0A2', '#BFD6CB'], 'veins', '#2C7A55', { count: 10, height: 100, spread: 74, size: 0.86, stem: SOFT }), flowers(fl('five', '#5F8BEA', WHITE), 7, 175, 0.26, 34, SOFT)],
  'Lupinus polyphyllus': [stalks('fingers', G, 'rib', '#6FC394', { count: 9, height: 110, spread: 74, size: 0.76 }), flowers(fl('spike', '#7B3FC4', '#F06BA8', '#A778E8'), 3, 175, 1.12, 18)],
  'Phlox subulata': [crown(leaf('narrow', G), '#17603B', { rx: 102, ry: 40, y: 282, count: 50, size: 0.2, flower: fl('five', '#E84FA8', WHITE), blooms: 24, bloom: 0.26 })],
  'Astrantia major': [stalks('maple', G, 'rib', '#6FC394', { count: 9, height: 105, spread: 70, size: 0.72 }), flowers(fl('fluff', '#F3D3DE', '#C2668E'), 5, 220, 0.5, 30)],
  'Monarda didyma': branches(leaf('ovate', G), fl('fluff', '#E0243C', '#8E1730'), { count: 7, height: 215, size: 0.42, per: 7, spread: 32, bloom: 0.76 }),
  'Aubrieta deltoidea': [crown(leaf('spoon', GREY, 'plain'), '#6A9E84', { rx: 104, ry: 38, y: 284, count: 50, size: 0.2, flower: fl('four', '#8A4FD8', YELLOW), blooms: 24, bloom: 0.26 })],
  'Papaver orientale': [stalks('feather', G, 'plain', PALE, { count: 11, height: 90, spread: 76, size: 0.92 }), flowers(fl('hibiscus', '#F0442E', '#3A1A2A', '#3A1A2A'), 3, 210, 0.95, 24)],
  'Symphyotrichum novi-belgii': branches(leaf('narrow', G), fl('daisy', '#8C6BF0', YELLOW), { count: 13, height: 185, size: 0.32, per: 7, spread: 52, bloom: 0.42 }),
  'Erigeron karvinskianus': [crown(leaf('narrow', LIGHT), '#239158', { rx: 100, ry: 48, y: 274, count: 44, size: 0.24, flower: fl('daisy', '#FBE3EA', YELLOW), blooms: 20, bloom: 0.26 })],
  'Iris × germanica': [blades(9, 175, 25, 34, 4, BLUE), flowers(['pansy', '#6B4FD8', '#A99CF6', YELLOW], 3, 230, 0.92, 14, SOFT)],
  'Echinops ritro': [branches(leaf('selloum', GREY), fl('ball', '#5F78E0', '#8FA2FF', '#4A5FC8'), { count: 5, height: 225, size: 0.6, per: 4, spread: 28, stem: '#9FBBA9', bloom: 0.66 })],
  'Helenium autumnale': branches(leaf('lance', G), fl('daisy', '#E85D1C', '#6E2A12'), { count: 7, height: 215, size: 0.4, per: 7, spread: 32, bloom: 0.62 }),
  'Tiarella cordifolia': [stalks('grape', LIGHT, 'veins', '#8E2F45', { count: 10, height: 80, spread: 78, size: 0.76, stem: '#A6424C' }), flowers(['spike', '#FCE4EE', WHITE, ROSE], 5, 145, 0.62, 28, '#A6424C')],
  'Delphinium elatum': [stalks('maple', G, 'rib', '#6FC394', { count: 9, height: 90, spread: 72, size: 0.8 }), flowers(['spike', '#3F55D8', '#6E80F2', WHITE], 3, 165, 1.32, 14)],
  'Phlomis russeliana': [stalks('heart', GREY, 'veins', '#D5E8DC', { count: 9, height: 70, spread: 80, size: 0.92 }), flowers(fl('ball', '#F2D34C', '#F9E58A', '#D9B52C'), 3, 215, 0.52, 18, '#7FB096'), flowers(fl('ball', '#F2D34C', '#F9E58A', '#D9B52C'), 3, 150, 0.46, 16, '#7FB096')],
  'Acanthus mollis': [stalks('selloum', DARK, 'rib', '#4F9A70', { count: 9, height: 105, spread: 74, size: 1.12, width: 6 }), flowers(['spike', '#8E5A82', WHITE, '#F3D3E8'], 2, 170, 1.12, 10)],
  'Centranthus ruber': branches(leaf('ovate', GREY), fl('umbel', '#E0355E', '#F27F9C', '#C2213F'), { count: 7, height: 205, size: 0.42, per: 6, spread: 36, stem: '#7FB096', bloom: 0.72 }),

  // Annuals
  'Centaurea cyanus': branches(leaf('narrow', GREY), fl('fluff', '#4A6BF0', '#2C3FA8'), { count: 7, height: 230, size: 0.4, per: 5, spread: 30, stem: '#7FB096', width: 3, bloom: 0.62 }),
  'Antirrhinum majus': [branches(leaf('lance', G), undefined, { count: 5, height: 130, size: 0.42, per: 8, spread: 32 }), flowers(['spike', '#F06BA8', '#FFC933', '#F9B4D3'], 5, 155, 0.92, 24)],
  'Papaver rhoeas': [branches(leaf('feather', G), fl('four', '#EE2E2E', '#2A1A24'), { count: 5, height: 225, size: 0.4, per: 4, spread: 30, bloom: 0.82, width: 3 })],
  'Lobularia maritima': [crown(leaf('narrow', GREY), '#6A9E84', { rx: 100, ry: 44, y: 278, count: 44, size: 0.2, flower: fl('ball', WHITE, SNOW, CREAM), blooms: 21, bloom: 0.24 })],
  'Jacobaea maritima': stalks('selloum', ['#C2D3CB', '#AEC2B8', '#D3E0D9'], 'plain', WHITE, { count: 13, height: 125, spread: 70, size: 0.72, stem: '#AEC2B8' }),
  'Myosotis sylvatica': [crown(leaf('oval', LIGHT), '#239158', { rx: 84, ry: 42, y: 278, count: 26, size: 0.34 }), flowers(fl('five', '#6E9CF2', YELLOW), 13, 135, 0.3, 52, SOFT)],
  'Begonia × tuberhybrida': [crown(leaf('heart', G), '#17603B', { rx: 90, ry: 58, y: 258, count: 24, size: 0.5, flower: fl('rose', '#FF6A3D', '#FFA25C', YELLOW), blooms: 6, bloom: 0.58 })],
  'Lathyrus odoratus': climb(leaf('oval', LIGHT), fl('pea', '#D95BB8', '#F9C2E4'), { blooms: 11, bloom: 0.46, size: 0.34, gap: 23, stem: SOFT }),
  'Glandularia × hybrida': trail(leaf('oak', G), { count: 9, length: 100, size: 0.26, gap: 16, flower: fl('ball', '#C24FD0', '#DE8CE6', WHITE), bloom: 0.42 }),
  'Viola cornuta': [crown(leaf('oval', LIGHT), '#239158', { rx: 84, ry: 42, y: 280, count: 28, size: 0.32 }), flowers(fl('pansy', VIOLET, PURPLE, YELLOW), 9, 105, 0.42, 48, SOFT)],
  'Borago officinalis': branches(leaf('oval', GREY, 'veins', '#D5E8DC'), fl('star', '#5B7BF0', WHITE), { count: 7, height: 190, size: 0.56, per: 5, spread: 42, stem: '#9FBBA9', width: 5, bloom: 0.56 }),
  'Eschscholzia californica': [stalks('feather', GREY, 'plain', PALE, { count: 11, height: 85, spread: 74, size: 0.72, stem: '#7FB096' }), flowers(fl('four', ORANGE, SUN), 5, 185, 0.66, 32, '#7FB096')],
  'Tagetes erecta': branches(leaf('pinnate', G), fl('double', SUN, YELLOW, ORANGE), { count: 5, height: 175, size: 0.56, per: 6, spread: 34, bloom: 0.92 }),
  'Nigella damascena': branches(leaf('feather', LIGHT), fl('star', '#7F9CF2', '#2C5A8C'), { count: 7, height: 200, size: 0.52, per: 6, spread: 36, width: 3, bloom: 0.62 }),
  'Lunaria annua': branches(leaf('heart', G, 'veins'), fl('coin', '#F1ECDC', '#D9CFB4'), { count: 7, height: 230, size: 0.46, per: 4, spread: 32, bloom: 0.5 })
};

export const DRAWN: readonly string[] = Object.keys(R);

const PLAIN: Layer[] = [branches(leaf('oval', G), undefined, { size: 0.55 })];

const known = new Map<string, Recipe>();

/** The recipe for a species; a relative's when it has none of its own. */
export function recipeFor(scientificName: string): Recipe {
  const seen = known.get(scientificName);
  if (seen) return seen;
  const genus = scientificName.split(' ')[0]!;
  const own = R[scientificName] ?? Object.entries(R).find(([name]) => name.split(' ')[0] === genus)?.[1] ?? PLAIN;
  const recipe: Recipe = { layers: Array.isArray(own) ? own : [own] };
  known.set(scientificName, recipe);
  return recipe;
}

/** Every colour a pot and what stands on it can have, by the name in the user DB. */
export const POT_COLOURS = {
  orange: '#FF5A36', blue: '#3D6BFF', white: '#FFFFFF', yellow: '#FFC933', pink: '#F08BC0',
  green: '#1F8451', lilac: '#9B7BE8', sky: '#9FD3F0', terracotta: '#B8613C', cream: '#F3E3C8'
} as const;
/** The colours the app picks from itself. Adding one here would change the pots people already have. */
export const POTS = ['#FF5A36', '#3D6BFF', '#FFFFFF', '#FFC933', '#F08BC0'];
/** Names in the user DB, in the order of `PotShape`. */
export const POT_SHAPES = ['classic', 'round', 'square', 'belly'] as const;
export const POT_DECORATIONS: readonly PotDecoration[] = ['heart', 'star', 'dots', 'stripes', 'zigzag'];

/** The same plant always stands in the same pot. Two of a kind differ, because `seed` is the id of the plant. */
export function potFor(seed: string): { pot: string; potShape: 0 | 1 | 2 } {
  let h = 7;
  for (const c of seed) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  return { pot: POTS[h % POTS.length]!, potShape: ((h >>> 5) % 3) as 0 | 1 | 2 };
}

/** How to draw a pot and its plant: what was chosen, and for the rest what the app picks for this seed. */
export function lookOptions(seed: string, look?: Omit<PlantLook, 'light' | 'shownAs'> | null): Omit<DrawOptions, 'droop'> {
  const own = potFor(seed);
  if (!look) return own;
  const shape = (POT_SHAPES as readonly (string | null)[]).indexOf(look.potShape);
  return {
    pot: Object.entries(POT_COLOURS).find(([name]) => name === look.potColour)?.[1] ?? own.pot,
    potShape: shape < 0 ? own.potShape : (shape as PotShape),
    decoration: POT_DECORATIONS.find((d) => d === look.potDecoration),
    decorationColour: Object.entries(POT_COLOURS).find(([name]) => name === look.potDecorationColour)?.[1],
    ...sizes(look.heightCm, look.potDiameterCm)
  };
}

/**
 * Centimetres to sizes on the drawing. The steps are smaller than in real life, so that a plant of 20 cm can still be
 * seen next to one of 150 cm. Without a pot width, the pot follows the plant half way.
 */
export function sizes(heightCm: number | null, potDiameterCm: number | null): { growth: number; potScale: number } {
  const clamp = (v: number, low: number, high: number) => Math.min(high, Math.max(low, v));
  const growth = heightCm === null ? 1 : clamp(Math.sqrt(heightCm / 150), 0.25, 1);
  return { growth, potScale: potDiameterCm === null ? (1 + growth) / 2 : clamp(Math.sqrt(potDiameterCm / 17), 0.6, 1.4) };
}
