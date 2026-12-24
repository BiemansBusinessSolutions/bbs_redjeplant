// The app's sync. It starts in +layout.svelte.
import { userDb } from '../userdb/index.svelte.ts';
import { SyncState } from './state.svelte.ts';

export const sync = new SyncState(userDb);
userDb.busy = () => sync.busy;
