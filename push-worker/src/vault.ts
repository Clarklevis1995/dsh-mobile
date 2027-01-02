import { DurableObject } from "cloudflare:workers";
import { credential, submit } from "./apns.ts";
import type { Notice } from "./apns.ts";
import {
	storedNotice,
	matchesEnvironment,
	enrollment,
	now,
	hash,
	grant,
	identity,
	assertion,
	openBinding,
	seal,
} from "./auth.ts";
import type { Command } from "./auth.ts";

type Device = {
	id: string;
	device: string;
	pub: string;
	counter: number;
	box: string;
	expires: number;
	active: string | null;
	activity_until: number | null;
};
type Job = {
	id: string;
	owner: string;
	device: string;
	created: number;
	event: string;
	data: string;
	due: number;
	attempt: number;
	status: number;
};
const day = 86_400;

// One SQLite instance per gateway signing key. All decisions that consume a
// nonce, quota or delivery lease are synchronous and precede network I/O.
export class GatewayVault extends DurableObject<Env> {
	private sql = this.ctx.storage.sql;
	constructor(ctx: DurableObjectState, env: Env) {
		super(ctx, env);
		this.sql.exec(`
 CREATE TABLE IF NOT EXISTS devices(id TEXT PRIMARY KEY,device TEXT UNIQUE,pub TEXT,counter INTEGER,box TEXT,expires INTEGER);
 CREATE TABLE IF NOT EXISTS nonces(id TEXT PRIMARY KEY,expires INTEGER);
 CREATE INDEX IF NOT EXISTS expiry ON nonces(expires);
 CREATE TABLE IF NOT EXISTS jobs(id TEXT PRIMARY KEY,owner TEXT,device TEXT,created INTEGER,event TEXT,data TEXT,due INTEGER,attempt INTEGER,status INTEGER);
 CREATE INDEX IF NOT EXISTS schedule ON jobs(due);
 CREATE INDEX IF NOT EXISTS daily ON jobs(created);
 CREATE INDEX IF NOT EXISTS minute ON jobs(device,created);`);
		const columns = this.sql.exec("PRAGMA table_info(devices)").toArray();
		if (!columns.some((c) => c.name === "active")) {
			this.sql.exec(
				"ALTER TABLE devices ADD COLUMN active TEXT; ALTER TABLE devices ADD COLUMN activity_until INTEGER",
			);
		}
	}
	private get(id: string) {
		return this.sql.exec<Device>("SELECT * FROM devices WHERE id=?", id).toArray()[0];
	}
	private consume(key: string, t: number) {
		return (
			this.sql.exec(
				"INSERT INTO nonces VALUES(?,?) ON CONFLICT(id) DO UPDATE SET expires=excluded.expires WHERE expires<=?",
				key,
				t + 300,
				t,
			).rowsWritten > 0
		);
	}
	private erase(id: string) {
		this.sql.exec(
			"UPDATE devices SET box='',active=NULL,activity_until=NULL WHERE id=? AND box<>''",
			id,
		);
		this.sql.exec(
			"UPDATE jobs SET data='',due=NULL,status=410 WHERE owner=? AND due IS NOT NULL",
			id,
		);
	}
	private async wake(t: number) {
		const alarm = await this.ctx.storage.getAlarm();
		if (alarm === null || alarm > t * 1000) {
			await this.ctx.storage.setAlarm(t * 1000);
		}
	}
	async register(payload: string, proof: string, pub?: string) {
		const v: unknown = JSON.parse(payload);
		if (!enrollment(v) || !matchesEnvironment(this.env, v.apnsEnvironment)) {
			return 400;
		}
		const id = identity(this.env, v);
		await this.wake(now() + 300);
		return this.ctx.storage.transactionSync(() => {
			const t = now(),
				previous = this.get(id);
			let count = previous?.counter ?? 0;
			if (!pub) {
				if (!previous || previous.pub === "simulator") {
					return 401;
				}
				try {
					count = assertion(this.env, previous.pub, count, payload, proof);
				} catch {
					return 401;
				}
				pub = previous.pub;
			} else if (previous && pub !== "simulator") {
				return 409;
			}
			if (!this.consume(hash(v.challenge), t)) {
				return 409;
			}
			if (v.snapshot.type === "push-unregister") {
				this.erase(id);
				this.sql.exec("UPDATE devices SET counter=? WHERE id=?", count, id);
				return 200;
			}
			if (!previous) {
				const other = this.sql
					.exec<Device>("SELECT * FROM devices WHERE device=?", v.device)
					.toArray()[0];
				if (other && other.expires > t && other.box) {
					return 409;
				}
				if (other) {
					this.sql.exec("DELETE FROM devices WHERE id=?", other.id);
				}
				if (Number(this.sql.exec("SELECT count(*) n FROM devices").one().n) >= 64) {
					return 429;
				}
			}
			this.sql.exec(
				"INSERT OR REPLACE INTO devices(id,device,pub,counter,box,expires,active,activity_until) VALUES(?,?,?,?,?,?,?,?)",
				id,
				v.device,
				pub,
				count,
				seal(this.env, id, v.snapshot),
				t + 30 * day,
				hash(grant(this.env, v)),
				v.snapshot.activityToken ? t + 8 * 3600 : null,
			);
			return 200;
		});
	}
	async execute(gateway: string, v: Command) {
		if (!matchesEnvironment(this.env, v.apnsEnvironment)) {
			return 400;
		}
		const d = this.sql.exec<Device>("SELECT * FROM devices WHERE device=?", v.device).toArray()[0];
		if (
			!d?.box ||
			d.expires <= now() ||
			(d.active ? d.active !== hash(v.subscription) : d.id !== v.subscription)
		) {
			return 410;
		}
		const id = d.id,
			job = hash(JSON.stringify([id, v.sessionId, v.eventId]));
		const result = this.ctx.storage.transactionSync(() => {
			const t = now();
			if (v.op === "revoke") {
				if (!this.consume(v.nonce, t)) {
					return 409;
				}
				this.erase(id);
				return 204;
			}
			const b = openBinding(this.env, id, d.box);
			if (v.event !== "test" && b.scope !== "all" && b.sessionId !== v.sessionId) {
				return 403;
			}
			if (
				this.sql.exec("SELECT id FROM nonces WHERE id=? AND expires>?", v.nonce, t).toArray().length
			) {
				return 409;
			}
			const existing = this.sql
				.exec<Job>("SELECT * FROM jobs WHERE id=? AND created>?", job, t - day)
				.toArray()[0];
			if (existing) {
				return existing.status;
			}
			const stats = this.sql
				.exec<{ n: number; last: number | null }>(
					"SELECT count(*) n,max(CASE WHEN event='test' THEN created END) last FROM jobs WHERE device=? AND created>?",
					v.device,
					t - 60,
				)
				.one();
			if (stats.n >= 10 || (v.event === "test" && stats.last !== null && stats.last > t - 10)) {
				return 429;
			}
			if (
				Number(this.sql.exec("SELECT count(*) n FROM jobs WHERE created>?", t - day).one().n) >= 300
			) {
				return 429;
			}
			if (!this.consume(v.nonce, t)) {
				return 409;
			}
			const data = JSON.stringify({
				gatewayId: gateway,
				sessionId: v.sessionId,
				event: v.event,
				eventId: v.eventId,
				timestamp: t,
			});
			this.sql.exec(
				"INSERT OR REPLACE INTO jobs VALUES(?,?,?,?,?,?,?,0,202)",
				job,
				id,
				v.device,
				t,
				v.event,
				data,
				t,
			);
			return 0;
		});
		if (result) {
			return result;
		}
		await this.wake(now() + 15);
		return this.deliver(job);
	}
	private async deliver(job: string) {
		const row = this.sql
			.exec<Job>("SELECT * FROM jobs WHERE id=? AND due<=?", job, now())
			.toArray()[0];
		if (!row) {
			return 202;
		}
		const d = this.get(row.owner);
		const finish = (status: number) => {
			this.sql.exec(
				"UPDATE jobs SET due=NULL,data='',status=? WHERE id=? AND due IS NOT NULL",
				status,
				job,
			);
			return status;
		};
		if (
			!d?.box ||
			d.expires <= now() ||
			row.created + (row.event === "test" ? 45 : 300) <= now() ||
			row.attempt >= 3
		) {
			return finish(410);
		}
		const b = openBinding(this.env, d.id, d.box);
		// Only execute() writes this fixed set of validated fields.
		const data: unknown = JSON.parse(row.data);
		if (!storedNotice(data)) {
			return finish(502);
		}
		const notice: Notice = { ...data, deviceToken: b.deviceToken, profileId: b.profileId };
		if (notice.event !== "test" && b.scope !== "all" && notice.sessionId !== b.sessionId) {
			return finish(403);
		}

		if (
			notice.event !== "test" &&
			(d.activity_until ?? 0) > now() &&
			(b.activitySessionId ?? b.sessionId) === notice.sessionId
		) {
			notice.activityToken = b.activityToken;
		}
		this.sql.exec("UPDATE jobs SET due=?,attempt=attempt+1 WHERE id=?", now() + 15, job);
		let status: number;
		try {
			const jwt = await credential(this.env, now());
			if (this.get(d.id)?.box !== d.box) {
				return finish(410);
			}
			status = await submit(
				notice,
				jwt,
				this.env.APNS_BUNDLE_ID,
				false,
				fetch,
				this.env.APNS_ENVIRONMENT,
			);
			if (status === 200) {
				// Never resubmit the alert if only the Live Activity update fails.
				finish(204);
				if (notice.activityToken && this.get(d.id)?.box === d.box) {
					try {
						const code = await submit(
							notice,
							jwt,
							this.env.APNS_BUNDLE_ID,
							true,
							fetch,
							this.env.APNS_ENVIRONMENT,
						);
						if (code === 410 && this.get(d.id)?.box === d.box) {
							delete b.activityToken;
							delete b.activitySessionId;
							this.sql.exec(
								"UPDATE devices SET box=?, activity_until=NULL WHERE id=?",
								seal(this.env, d.id, b),
								d.id,
							);
						}
						if (code !== 200) {
							return 207;
						}
					} catch {
						return 207;
					}
				}
				return 204;
			}
		} catch {
			status = 502;
		}
		if (status === 410 && this.get(d.id)?.box === d.box) {
			this.erase(d.id);
			return 410;
		}
		if ((status === 429 || status >= 500) && row.attempt < 2 && row.event !== "test") {
			const due = now() + (row.attempt === 0 ? 5 : 20);
			this.sql.exec("UPDATE jobs SET due=? WHERE id=? AND due IS NOT NULL", due, job);
			await this.wake(due);
			return 202;
		}
		return finish(status === 429 ? 429 : 502);
	}
	async alarm() {
		const t = now();
		this.sql.exec("DELETE FROM nonces WHERE expires<=?", t);
		this.sql.exec("DELETE FROM jobs WHERE created<=?", t - day);
		this.sql.exec(
			"UPDATE devices SET box='',active=NULL,activity_until=NULL WHERE expires<=? AND box<>''",
			t,
		);
		this.sql.exec("DELETE FROM devices WHERE expires<=?", t - 30 * day);
		for (const d of this.sql
			.exec<Device>("SELECT * FROM devices WHERE activity_until<=?", t)
			.toArray()) {
			const binding = openBinding(this.env, d.id, d.box);
			delete binding.activityToken;
			delete binding.activitySessionId;
			this.sql.exec(
				"UPDATE devices SET box=?,activity_until=NULL WHERE id=?",
				seal(this.env, d.id, binding),
				d.id,
			);
		}
		const work = this.sql
			.exec<Job>("SELECT id FROM jobs WHERE due<=? ORDER BY due LIMIT 4", t)
			.toArray();
		if (work.length) {
			await this.wake(t + 15);
		}
		await Promise.all(work.map((r) => this.deliver(r.id)));
		const next = this.sql
			.exec<{ t: number | null }>(`SELECT min(t) t FROM (
 SELECT min(due) t FROM jobs UNION ALL SELECT min(expires) FROM nonces UNION ALL
 SELECT min(activity_until) FROM devices UNION ALL SELECT min(created)+86400 FROM jobs UNION ALL SELECT min(expires+CASE WHEN box='' THEN 2592000 ELSE 0 END) FROM devices)`)
			.one().t;
		if (next !== null) {
			await this.wake(Math.max(next, now() + 1));
		}
	}
}
