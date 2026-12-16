// The browser checks the downloaded plant DB against the manifest before opening it.
export interface PlantDbManifest {
  schema_version: string;
  data_version: string;
  species_count: number;
  size: number;
  sha384: string;
  url?: string;
}

export async function verifyPlantDb(bytes: Uint8Array, manifest: Pick<PlantDbManifest, 'size' | 'sha384'>): Promise<void> {
  if (bytes.byteLength !== manifest.size) {
    throw new Error(`plant DB size ${bytes.byteLength} does not match the manifest (${manifest.size})`);
  }
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-384', bytes as Uint8Array<ArrayBuffer>));
  const hex = Array.from(digest, (b) => b.toString(16).padStart(2, '0')).join('');
  if (hex !== manifest.sha384) throw new Error('plant DB SHA-384 does not match the manifest');
}
