// Local reminder notifications. The web has no scheduled local notifications, and push would need a
// third-party service, so the app checks while it is open (at start, when it comes back to the
// foreground, and every 15 minutes) and notifies once a day per due reminder. Phones freeze
// backgrounded apps, so the Today list on My plants is the reliable place. Nothing leaves the device.
import { localDate } from '../userdb/time.ts';
import { dueReminders, toNotify } from './reminders.ts';
import type { ReminderRow } from '../userdb/repo.ts';

const ENABLED_KEY = 'rjp.notify';
const NOTIFIED_KEY = 'rjp.notified';
const CHECK_EVERY_MS = 15 * 60_000;

export type NotifySupport = 'unsupported' | 'denied' | 'off' | 'on';

function readNotified(): { date: string; ids: string[] } | null {
  try {
    const v = JSON.parse(localStorage.getItem(NOTIFIED_KEY) ?? 'null') as unknown;
    if (v && typeof v === 'object' && 'date' in v && 'ids' in v && Array.isArray(v.ids)) return v as { date: string; ids: string[] };
  } catch {
    // A broken value is treated as "nothing notified yet".
  }
  return null;
}

class Notifier {
  status = $state<NotifySupport>('off');
  #timer: ReturnType<typeof setInterval> | undefined;

  constructor() {
    if (typeof window === 'undefined') return;
    this.#refresh();
  }

  #refresh(): void {
    if (!('Notification' in window)) this.status = 'unsupported';
    else if (Notification.permission === 'denied') this.status = 'denied';
    else this.status = Notification.permission === 'granted' && localStorage.getItem(ENABLED_KEY) === '1' ? 'on' : 'off';
  }

  /** Turns notifications on; asks for permission, so call it from a user gesture. */
  async enable(): Promise<void> {
    if (!('Notification' in window)) return;
    const permission = await Notification.requestPermission();
    if (permission === 'granted') localStorage.setItem(ENABLED_KEY, '1');
    this.#refresh();
  }

  disable(): void {
    localStorage.removeItem(ENABLED_KEY);
    this.#refresh();
  }

  /** Checks now, when the app becomes visible again, and every 15 minutes while it runs. */
  watch(load: () => Promise<ReminderRow[]>, message: (count: number) => { title: string; body: string }): () => void {
    const check = () => void this.check(load, message).catch(() => {});
    const onVisible = () => {
      if (document.visibilityState === 'visible') check();
    };
    check();
    this.#timer = setInterval(check, CHECK_EVERY_MS);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearInterval(this.#timer);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }

  async check(load: () => Promise<ReminderRow[]>, message: (count: number) => { title: string; body: string }): Promise<void> {
    this.#refresh();
    if (this.status !== 'on') return;
    const today = localDate();
    const due = dueReminders(await load(), today);
    const fresh = toNotify(due, today, readNotified());
    if (fresh.length === 0) return;
    const { title, body } = message(due.length);
    const options: NotificationOptions = { body, tag: 'rjp-due', icon: '/icons/icon-192.png' };
    // Android Chrome (and the Play app) only allow notifications through the service worker.
    const registration = await navigator.serviceWorker?.getRegistration();
    if (registration) await registration.showNotification(title, options);
    else new Notification(title, options);
    localStorage.setItem(NOTIFIED_KEY, JSON.stringify({ date: today, ids: due.map((r) => r.id) }));
  }
}

export const notifier = new Notifier();
