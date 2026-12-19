/** Fault types the dock may report. Matches the app's `FaultType` enum, in the same order. */
export const FAULT_TYPES = ['AC_NOT_RESPONDING', 'TV_NOT_RESPONDING', 'POWER_RESTORE_FAILED', 'DOCK_UNPLUGGED'] as const;
export type FaultType = (typeof FAULT_TYPES)[number];

/** A home is named by a label, never by a person's name. Matches the app's `HomeLabel`. */
export const HOME_LABELS = ['MAA', 'PAPA', 'NANI', 'NANA', 'DADI', 'DADA', 'GHAR'] as const;
export type HomeLabel = (typeof HOME_LABELS)[number];

export interface Home {
  id: string;
  label: HomeLabel;
  /** SHA-256 of the dock's token. The token itself is never stored. */
  deviceHash: string;
  /** SHA-256 of the child's status-page token. */
  childHash: string;
  /** Single-use Telegram link code; null once used or expired. */
  linkCode: string | null;
  linkExpires: number | null;
  tgChat: number | null;
  ntfyTopic: string;
  allowed: FaultType[];
  created: number;
}

export interface Alert {
  id: string;
  homeId: string;
  type: FaultType;
  /** The dock's idempotency key: a retry with the same key is the same alert. */
  key: string;
  /** The fault happened at night and the dock held it until morning. */
  night: boolean;
  created: number;
  /** Where the push went ("tg:<chat>:<message>" or "ntfy:<id>"), so resolving can remove it. */
  msgRef: string | null;
}

export interface Store {
  createHome(h: Home): Promise<void>;
  homeById(id: string): Promise<Home | null>;
  homeByDeviceHash(hash: string): Promise<Home | null>;
  homeByChildHash(hash: string): Promise<Home | null>;
  /** How many homes were made at or after [since], across all callers. */
  homesSince(since: number): Promise<number>;
  /** Clears the code and returns its home; null if the code is unknown or expired (an expired code is cleared too). */
  consumeLinkCode(code: string, now: number): Promise<Home | null>;
  setChat(homeId: string, chat: number): Promise<void>;
  setAllowed(homeId: string, allowed: FaultType[]): Promise<void>;
  /** Idempotent on (homeId, key): a second insert returns the first alert with created = false. */
  insertAlert(a: Alert): Promise<{ alert: Alert; created: boolean }>;
  alertByKey(homeId: string, key: string): Promise<Alert | null>;
  setMsgRef(alertId: string, ref: string): Promise<void>;
  countSince(homeId: string, since: number): Promise<number>;
  /** Oldest first. */
  openAlerts(homeId: string): Promise<Alert[]>;
  deleteAlert(homeId: string, id: string): Promise<Alert | null>;
  /** Deletes the home and all its alerts. */
  deleteHome(homeId: string): Promise<void>;
}

export interface Notifier {
  /** Pushes the alert's fixed message; returns a reference for [remove], or null if nothing was sent. Throws if the push failed. */
  send(home: Home, a: Alert): Promise<string | null>;
  /** Best effort: removes what [send] pushed. Never throws. */
  remove(home: Home, a: Alert): Promise<void>;
}

export interface Deps {
  store: Store;
  notifier: Notifier;
  now: () => number;
  randomBytes: (n: number) => Uint8Array;
  /** Telegram webhook secret (path and header). Empty turns the webhook off. */
  tgSecret: string;
  /** Hall mode: the page says "LAN mode" and refreshes itself. */
  lanMode?: boolean;
  /** ntfy server, when the ntfy fallback is on: the status page then shows the child how to subscribe. */
  ntfyBase?: string | null;
}
