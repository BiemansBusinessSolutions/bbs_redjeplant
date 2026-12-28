// The devices of a garden (shared/sync/SPEC.md §9).

export interface Device {
  /** In hex. */
  id: string;
  /** Empty when it could not be read. */
  name: string;
  app: 'web' | 'android' | 'ios' | null;
  /** The local date on which it was last seen. */
  seen: string | null;
}

/** `iPhone, Safari`: enough to tell the devices of one person apart. */
export function deviceName(agent: string, touchPoints = 0): string {
  const first = (names: [RegExp, string][]): string | undefined => names.find(([re]) => re.test(agent))?.[1];
  const system = first([
    [/iPhone/, 'iPhone'],
    // An iPad says that it is a Mac.
    [touchPoints > 1 ? /iPad|Macintosh/ : /iPad/, 'iPad'],
    [/Android/, 'Android'],
    [/Windows/, 'Windows'],
    [/CrOS/, 'Chromebook'],
    [/Macintosh/, 'Mac'],
    [/Linux/, 'Linux']
  ]);
  const browser = first([
    [/Edg/, 'Edge'],
    [/OPR|OPT/, 'Opera'],
    [/SamsungBrowser/, 'Samsung Internet'],
    [/Firefox|FxiOS/, 'Firefox'],
    [/Chrome|CriOS/, 'Chrome'],
    [/Safari/, 'Safari']
  ]);
  return [system, browser].filter(Boolean).join(', ') || 'Browser';
}

/** What another device wrote about itself, checked. */
export function readDevice(id: string, json: string): Device {
  const { name, app, seen } = JSON.parse(json) as Record<string, unknown>;
  return {
    id,
    name: typeof name === 'string' ? [...name].slice(0, 60).join('') : '',
    app: app === 'web' || app === 'android' || app === 'ios' ? app : null,
    seen: typeof seen === 'string' && /^\d{4}-\d\d-\d\d$/.test(seen) && !Number.isNaN(Date.parse(seen)) ? seen : null
  };
}

/** This device first, then the one that was seen last. */
export const inOrder = (devices: Device[], own: string): Device[] =>
  devices.toSorted((a, b) => Number(b.id === own) - Number(a.id === own) || (b.seen ?? '').localeCompare(a.seen ?? ''));
