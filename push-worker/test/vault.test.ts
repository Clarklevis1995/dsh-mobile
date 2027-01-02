import { env, exports as workers } from "cloudflare:workers";
import { runInDurableObject, runDurableObjectAlarm } from "cloudflare:test";
import { expect, it, vi, afterEach } from "vite-plus/test";
import { randomBytes, generateKeyPairSync, sign } from "node:crypto";
import { Buffer } from "node:buffer";
import { grant, challenge, hash, now, seal, openBinding } from "../src/auth.ts";
import type { Command, Enrollment, Binding } from "../src/auth.ts";
const random = () => randomBytes(32).toString("hex");
const b: Binding = {
	profileId: "phone",
	type: "push-register",
	deviceToken: random(),
	sessionId: "a",
};
afterEach(() => {
	vi.unstubAllGlobals();
});
async function fixture() {
	const pair = generateKeyPairSync("ed25519");
	const pub = Buffer.from(pair.publicKey.export({ format: "jwk" }).x ?? "", "base64url");
	const gateway = hash(pub),
		device = random();
	const v: Enrollment = {
		gateway,
		device,
		keyId: "simulator",
		challenge: challenge(env, gateway, device),
		snapshot: b,
	};
	const stub = workers.GatewayVault.getByName(gateway);
	const post = vi.fn(async () => new Response(null, { status: 200 }));
	vi.stubGlobal("fetch", post);
	const cmd: Command = {
		op: "send",
		event: "question",
		sessionId: "a",
		eventId: "first",
		nonce: random(),
		timestamp: now(),
		device,
		subscription: grant(env, v),
	};
	const payload = JSON.stringify(v);
	expect(await stub.register(payload, "", "simulator")).toBe(200);
	const send = (args: Partial<Command> = {}) => stub.execute(gateway, { ...cmd, ...args });
	return {
		v,
		stub,
		cmd,
		payload,
		send,
		post,
		request: (bad = false) => {
			const body = JSON.stringify(cmd);
			return workers.default.fetch("https://push-dev.whaleness.cc/v2/push", {
				method: "POST",
				body,
				headers: {
					"x-push-key": pub.toString("hex"),
					"x-push-signature": sign(
						null,
						Buffer.from(body + (bad ? "x" : "")),
						pair.privateKey,
					).toString("hex"),
				},
			});
		},
	};
}
it("rejects invalid signatures, duplicate challenges, replayed nonces and wrong scopes", async () => {
	const f = await fixture();
	expect(await f.stub.register(f.payload, "", "simulator")).toBe(409);
	expect((await f.request(true)).status).toBe(401);
	expect(await f.send({ sessionId: "b" })).toBe(403);
	expect((await f.request()).status).toBe(204);
	expect((await f.request()).status).toBe(409);
	expect(f.post).toHaveBeenCalledTimes(1);
});
it("reserves a single delivery under contention, enforces device quotas and revokes", async () => {
	const { send, post } = await fixture();
	await Promise.all(Array.from({ length: 12 }, () => send({ nonce: random() })));
	expect(post).toHaveBeenCalledTimes(1);
	for (let i = 0; i < 9; i++) {
		expect(await send({ eventId: String(i), nonce: random() })).toBe(204);
	}
	expect(await send({ eventId: "limited", nonce: random() })).toBe(429);
	expect(await send({ op: "revoke", nonce: random() })).toBe(204);
	expect(await send({ eventId: "after", nonce: random() })).toBe(410);
	expect(post).toHaveBeenCalledTimes(10);
});
it("retries transient errors from persisted jobs", async () => {
	const { stub, send, post } = await fixture();
	post.mockResolvedValueOnce(new Response(null, { status: 503 }));
	expect(await send()).toBe(202);
	await runInDurableObject(stub, (_, ctx) => {
		ctx.storage.sql.exec("UPDATE jobs SET due=0");
	});
	await runDurableObjectAlarm(stub);
	expect(await send({ nonce: random() })).toBe(204);
	expect(post).toHaveBeenCalledTimes(2);
});
it("seals tokens with the subscription as authenticated data", () => {
	const box = seal(env, "a", b);
	expect(box).not.toContain(b.deviceToken);
	expect(openBinding(env, "a", box)).toEqual(b);
	expect(() => openBinding(env, "b", box)).toThrow();
});

it("enforces the 10-second test cooldown and rolling gateway limit", async () => {
	const { send, stub, post } = await fixture();
	const test = { event: "test", sessionId: "test", eventId: crypto.randomUUID() } as const;
	expect(await send(test)).toBe(204);
	expect(await send({ ...test, nonce: random(), eventId: crypto.randomUUID() })).toBe(429);
	await runInDurableObject(stub, (_, ctx) => {
		ctx.storage.sql.exec(
			`WITH RECURSIVE seq(x) AS (VALUES(1) UNION ALL SELECT x+1 FROM seq WHERE x<299)
 INSERT INTO jobs SELECT x,'other','other',?,'completed','',NULL,1,204 FROM seq`,
			now() - 3600,
		);
	});
	expect(await send({ nonce: random() })).toBe(429);
	expect(post).toHaveBeenCalledTimes(1);
});
it("cancels a scheduled retry on revocation and drops ciphertext on APNs 410", async () => {
	const f = await fixture();
	f.post.mockResolvedValueOnce(new Response(null, { status: 503 }));
	expect(await f.send()).toBe(202);
	expect(await f.send({ op: "revoke", nonce: random() })).toBe(204);
	await runDurableObjectAlarm(f.stub);
	expect(f.post).toHaveBeenCalledTimes(1);
	const g = await fixture();
	g.post.mockResolvedValueOnce(new Response(null, { status: 410 }));
	expect(await g.send()).toBe(410);
	expect(await g.send({ nonce: random(), eventId: "next" })).toBe(410);
	expect(
		await runInDurableObject(
			g.stub,
			(_, ctx) => ctx.storage.sql.exec("SELECT box FROM devices").one().box,
		),
	).toBe("");
});
it("blocks invalid registration before using the gateway database", async () => {
	const gateway = random(),
		device = random();
	const payload = JSON.stringify({
		gateway,
		device,
		keyId: "simulator",
		challenge: challenge(env, gateway, device),
		snapshot: b,
	});
	const request = await workers.default.fetch("https://push-dev.whaleness.cc/v2/register", {
		method: "POST",
		body: JSON.stringify({ payload, proof: "invalid" }),
	});
	expect(request.status).toBe(401);
});

it("rotates without resetting deduplication or extending Live Activities", async () => {
	const { stub, send, v, post } = await fixture();
	expect(await send()).toBe(204);
	const next = {
		...v,
		challenge: challenge(env, v.gateway, v.device),
		snapshot: { ...b, activityToken: random() },
	};
	expect(await stub.register(JSON.stringify(next), "", "simulator")).toBe(200);
	expect(await send({ op: "revoke", nonce: random() })).toBe(410);
	expect(await send({ nonce: random() })).toBe(410);
	const subscription = grant(env, next);
	expect(await send({ subscription, nonce: random() })).toBe(204);
	expect(post).toHaveBeenCalledTimes(1);
	await runInDurableObject(stub, (_, ctx) => {
		const sql = ctx.storage.sql;
		const row = sql.exec("SELECT expires,activity_until FROM devices").one();
		expect(Number(row.expires) - now()).toBeCloseTo(30 * 86_400, -1);
		expect(Number(row.activity_until) - now()).toBeCloseTo(8 * 3600, -1);
		sql.exec("UPDATE devices SET activity_until=0");
	});
	await runDurableObjectAlarm(stub);
	expect(await send({ subscription, nonce: random(), eventId: "second" })).toBe(204);
	expect(post).toHaveBeenCalledTimes(2);
	await runInDurableObject(stub, (_, ctx) => {
		ctx.storage.sql.exec("UPDATE devices SET expires=0");
	});
	expect(await send({ subscription, nonce: random() })).toBe(410);
});

it("sends alerts for all sessions but updates only the App's tracked activity", async () => {
	const { stub, send, v, post } = await fixture();
	const next: Enrollment = {
		...v,
		challenge: challenge(env, v.gateway, v.device),
		snapshot: {
			type: "push-register",
			scope: "all",
			profileId: "phone",
			deviceToken: b.deviceToken,
			activitySessionId: "phone-session",
			activityToken: random(),
		},
	};
	expect(await stub.register(JSON.stringify(next), "", "simulator")).toBe(200);
	const subscription = grant(env, next);
	expect(await send({ subscription, sessionId: "web", event: "completed", nonce: random() })).toBe(
		204,
	);
	expect(post).toHaveBeenCalledTimes(1);
	expect(
		await send({ subscription, sessionId: "phone-session", event: "question", nonce: random() }),
	).toBe(204);
	expect(post).toHaveBeenCalledTimes(3);
	expect(
		await send({
			subscription,
			sessionId: "web",
			event: "approval",
			eventId: "another",
			nonce: random(),
		}),
	).toBe(204);
	expect(post).toHaveBeenCalledTimes(4);
});
