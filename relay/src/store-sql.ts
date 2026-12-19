import type { Sql } from './sql.ts';
import type { Alert, FaultType, Home, HomeLabel, Store } from './types.ts';

interface HomeRow {
  id: string; label: string; device_hash: string; child_hash: string; link_code: string | null; link_expires: number | null;
  tg_chat: number | null; ntfy_topic: string; allowed: string; created: number;
}

interface AlertRow { id: string; home_id: string; type: string; key: string; night: number; created: number; msg_ref: string | null }

const toHome = (r: HomeRow): Home => ({
  id: r.id, label: r.label as HomeLabel, deviceHash: r.device_hash, childHash: r.child_hash, linkCode: r.link_code,
  linkExpires: r.link_expires, tgChat: r.tg_chat, ntfyTopic: r.ntfy_topic, allowed: JSON.parse(r.allowed) as FaultType[],
  created: r.created,
});

const toAlert = (r: AlertRow): Alert => ({
  id: r.id, homeId: r.home_id, type: r.type as FaultType, key: r.key, night: r.night === 1, created: r.created, msgRef: r.msg_ref,
});

/** The store on D1 or SQLite; schema in schema.sql. */
export class SqlStore implements Store {
  private readonly db: Sql;

  constructor(db: Sql) {
    this.db = db;
  }

  async createHome(h: Home) {
    await this.db.run(
      'INSERT INTO homes (id, label, device_hash, child_hash, link_code, link_expires, tg_chat, ntfy_topic, allowed, created) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
      [h.id, h.label, h.deviceHash, h.childHash, h.linkCode, h.linkExpires, h.tgChat, h.ntfyTopic, JSON.stringify(h.allowed), h.created],
    );
  }

  homeById(id: string) { return this.home('SELECT * FROM homes WHERE id = ?', id); }

  homeByDeviceHash(hash: string) { return this.home('SELECT * FROM homes WHERE device_hash = ?', hash); }

  homeByChildHash(hash: string) { return this.home('SELECT * FROM homes WHERE child_hash = ?', hash); }

  async homesSince(since: number) {
    const r = await this.db.first<{ n: number }>('SELECT COUNT(*) AS n FROM homes WHERE created >= ?', [since]);
    return r?.n ?? 0;
  }

  async consumeLinkCode(code: string, now: number) {
    // One statement, so two chats racing for the same code can't both win.
    const r = await this.db.first<HomeRow>(
      'UPDATE homes SET link_code = NULL, link_expires = NULL WHERE link_code = ? AND link_expires > ? RETURNING *', [code, now]);
    if (r) return toHome(r);
    await this.db.run('UPDATE homes SET link_code = NULL, link_expires = NULL WHERE link_code = ?', [code]);
    return null;
  }

  async setChat(homeId: string, chat: number) { await this.db.run('UPDATE homes SET tg_chat = ? WHERE id = ?', [chat, homeId]); }

  async setAllowed(homeId: string, allowed: FaultType[]) {
    await this.db.run('UPDATE homes SET allowed = ? WHERE id = ?', [JSON.stringify(allowed), homeId]);
  }

  async insertAlert(a: Alert) {
    const n = await this.db.run(
      'INSERT INTO alerts (id, home_id, type, key, night, created, msg_ref) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (home_id, key) DO NOTHING',
      [a.id, a.homeId, a.type, a.key, a.night ? 1 : 0, a.created, a.msgRef],
    );
    if (n === 1) return { alert: a, created: true };
    const old = await this.alertByKey(a.homeId, a.key);
    if (!old) throw new Error('alert was neither inserted nor found');
    return { alert: old, created: false };
  }

  async alertByKey(homeId: string, key: string) {
    const r = await this.db.first<AlertRow>('SELECT * FROM alerts WHERE home_id = ? AND key = ?', [homeId, key]);
    return r ? toAlert(r) : null;
  }

  async setMsgRef(alertId: string, ref: string) { await this.db.run('UPDATE alerts SET msg_ref = ? WHERE id = ?', [ref, alertId]); }

  async countSince(homeId: string, since: number) {
    const r = await this.db.first<{ n: number }>('SELECT COUNT(*) AS n FROM alerts WHERE home_id = ? AND created >= ?', [homeId, since]);
    return r?.n ?? 0;
  }

  async openAlerts(homeId: string) {
    return (await this.db.all<AlertRow>('SELECT * FROM alerts WHERE home_id = ? ORDER BY created, id', [homeId])).map(toAlert);
  }

  async deleteAlert(homeId: string, id: string) {
    const r = await this.db.first<AlertRow>('DELETE FROM alerts WHERE home_id = ? AND id = ? RETURNING *', [homeId, id]);
    return r ? toAlert(r) : null;
  }

  async deleteHome(homeId: string) {
    await this.db.batch([
      ['DELETE FROM alerts WHERE home_id = ?', [homeId]],
      ['DELETE FROM homes WHERE id = ?', [homeId]],
    ]);
  }

  private async home(sql: string, v: string) {
    const r = await this.db.first<HomeRow>(sql, [v]);
    return r ? toHome(r) : null;
  }
}
