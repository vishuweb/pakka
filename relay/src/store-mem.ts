import type { Alert, FaultType, Home, Store } from './types.ts';

/** The store for tests. Returns copies, so a caller can't change what is stored. */
export class MemStore implements Store {
  private homes = new Map<string, Home>();
  private alerts = new Map<string, Alert>();

  async createHome(h: Home) { this.homes.set(h.id, structuredClone(h)); }

  async homeById(id: string) { return copy(this.homes.get(id)); }

  async homeByDeviceHash(hash: string) { return copy([...this.homes.values()].find((h) => h.deviceHash === hash)); }

  async homesSince(since: number) { return [...this.homes.values()].filter((h) => h.created >= since).length; }

  async homeByChildHash(hash: string) { return copy([...this.homes.values()].find((h) => h.childHash === hash)); }

  async consumeLinkCode(code: string, now: number) {
    const h = [...this.homes.values()].find((x) => x.linkCode === code);
    if (!h) return null;
    const live = h.linkExpires !== null && h.linkExpires > now;
    h.linkCode = null;
    h.linkExpires = null;
    return live ? copy(h) : null;
  }

  async setChat(homeId: string, chat: number) { const h = this.homes.get(homeId); if (h) h.tgChat = chat; }

  async setAllowed(homeId: string, allowed: FaultType[]) { const h = this.homes.get(homeId); if (h) h.allowed = [...allowed]; }

  async insertAlert(a: Alert) {
    const old = [...this.alerts.values()].find((x) => x.homeId === a.homeId && x.key === a.key);
    if (old) return { alert: structuredClone(old), created: false };
    this.alerts.set(a.id, structuredClone(a));
    return { alert: structuredClone(a), created: true };
  }

  async alertByKey(homeId: string, key: string) {
    return copy([...this.alerts.values()].find((x) => x.homeId === homeId && x.key === key));
  }

  async setMsgRef(alertId: string, ref: string) { const a = this.alerts.get(alertId); if (a) a.msgRef = ref; }

  async countSince(homeId: string, since: number) {
    return [...this.alerts.values()].filter((a) => a.homeId === homeId && a.created >= since).length;
  }

  async openAlerts(homeId: string) {
    return [...this.alerts.values()]
      .filter((a) => a.homeId === homeId)
      .sort((x, y) => x.created - y.created || (x.id < y.id ? -1 : 1))
      .map((a) => structuredClone(a));
  }

  async deleteAlert(homeId: string, id: string) {
    const a = this.alerts.get(id);
    if (!a || a.homeId !== homeId) return null;
    this.alerts.delete(id);
    return a;
  }

  async deleteHome(homeId: string) {
    for (const [id, a] of this.alerts) if (a.homeId === homeId) this.alerts.delete(id);
    this.homes.delete(homeId);
  }
}

const copy = <T>(x: T | undefined): T | null => (x === undefined ? null : structuredClone(x));
