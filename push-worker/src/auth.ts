import {
	createHash,
	createHmac,
	randomBytes,
	timingSafeEqual,
	createCipheriv,
	createDecipheriv,
} from "node:crypto";
import { Buffer } from "node:buffer";
import { verifyAttestation, verifyAssertion } from "node-app-attest";
import { messages } from "./apns.ts";
import type { Notice } from "./apns.ts";

export const now = () => Math.floor(Date.now() / 1000);
export const hash = (s: string | Uint8Array) => createHash("sha256").update(s).digest("hex");
export const hex = (s: unknown): s is string => typeof s === "string" && /^[a-f0-9]{64}$/.test(s);
const valid = (s: unknown, n: number): s is string =>
	typeof s === "string" &&
	s.length <= n &&
	!!s.trim() &&
	Array.from(s).every((c) => c.charCodeAt(0) >= 32);
const token = (s: unknown) => valid(s, 512) && /^(?:[a-f0-9]{2}){16,256}$/.test(s);
export type Binding = {
	type: "push-register";
	profileId: string;
	sessionId?: string;
	scope?: "all";
	deviceToken: string;
	activityToken?: string;
	activitySessionId?: string;
};
export type Enrollment = {
	apnsEnvironment?: string;
	gateway: string;
	device: string;
	keyId: string;
	challenge: string;
	snapshot: Binding | { type: "push-unregister" };
	subscription?: string;
};
export type Command = Pick<Notice, "sessionId" | "eventId" | "event" | "timestamp"> & {
	op: "send" | "revoke";
	apnsEnvironment?: string;
	nonce: string;
	device: string;
	subscription: string;
};
// Treat fields as untrusted until their individual values have been checked.
interface InputFields {
	apnsEnvironment?: unknown;
	type?: unknown;
	profileId?: unknown;
	sessionId?: unknown;
	scope?: unknown;
	deviceToken?: unknown;
	activityToken?: unknown;
	activitySessionId?: unknown;
	gateway?: unknown;
	device?: unknown;
	keyId?: unknown;
	challenge?: unknown;
	snapshot?: unknown;
	subscription?: unknown;
	eventId?: unknown;
	event?: unknown;
	timestamp?: unknown;
	op?: unknown;
	nonce?: unknown;
	payload?: unknown;
	proof?: unknown;
	gatewayId?: unknown;
}
export function record(v: unknown): v is InputFields {
	return typeof v === "object" && v !== null && !Array.isArray(v);
}
export function storedNotice(
	v: unknown,
): v is Pick<Notice, "gatewayId" | "eventId" | "sessionId" | "timestamp" | "event"> {
	return (
		record(v) &&
		hex(v.gatewayId) &&
		valid(v.eventId, 320) &&
		valid(v.sessionId, 256) &&
		typeof v.timestamp === "number" &&
		valid(v.event, 16) &&
		Object.hasOwn(messages, v.event)
	);
}
export function command(v: unknown): v is Command {
	if (
		!record(v) ||
		typeof v.timestamp !== "number" ||
		!valid(v.subscription, 129) ||
		!hex(v.device) ||
		!hex(v.nonce) ||
		!Number.isSafeInteger(v.timestamp) ||
		Math.abs(now() - v.timestamp) > 60
	) {
		return false;
	}
	if (v.op === "revoke") {
		return true;
	}
	return (
		v.op === "send" &&
		valid(v.sessionId, 256) &&
		valid(v.eventId, 320) &&
		valid(v.event, 16) &&
		Object.hasOwn(messages, v.event) &&
		(v.event !== "test" || (v.sessionId === "test" && /^[0-9a-f-]{36}$/i.test(v.eventId)))
	);
}
export function enrollment(v: unknown): v is Enrollment {
	if (
		!record(v) ||
		!record(v.snapshot) ||
		(v.subscription !== undefined && !valid(v.subscription, 129)) ||
		!hex(v.gateway) ||
		!hex(v.device) ||
		!valid(v.keyId, 128) ||
		!valid(v.challenge, 160)
	) {
		return false;
	}
	return v.snapshot.type === "push-unregister" || binding(v.snapshot);
}
function binding(b: unknown): b is Binding {
	if (!record(b)) {
		return false;
	}

	return (
		b?.type === "push-register" &&
		valid(b.profileId, 128) &&
		token(b.deviceToken) &&
		(b.scope === "all"
			? b.sessionId === undefined
			: b.scope === undefined && valid(b.sessionId, 256)) &&
		(b.activityToken === undefined ||
			(token(b.activityToken) &&
				(b.scope === "all" ? valid(b.activitySessionId, 256) : b.activitySessionId === undefined)))
	);
}
function key(s: string) {
	if (!hex(s)) {
		throw Error("configuration");
	}
	return Buffer.from(s, "hex");
}
// Preserve existing sandbox grants. Separate the production MAC domain even in
// the event of an operator accidentally reusing a secret.
function mac(env: Env, ...fields: Array<string>) {
	if (env.APNS_ENVIRONMENT === "production") {
		fields.unshift("production-v2");
	}
	return createHmac("sha256", key(env.MAC_KEY)).update(JSON.stringify(fields)).digest("hex");
}
function matches(a: unknown, b: string) {
	return hex(a) && timingSafeEqual(Buffer.from(a), Buffer.from(b));
}
export function challenge(env: Env, gateway: string, device: string) {
	const seed = now() + "." + randomBytes(16).toString("hex");
	return seed + "." + mac(env, "challenge", gateway, device, seed);
}
export function current(env: Env, v: Enrollment) {
	const [t, n, s, ...extra] = v.challenge.split(".");
	return (
		!extra.length &&
		/^\d{10}$/.test(t) &&
		/^[a-f0-9]{32}$/.test(n) &&
		Number(t) <= now() &&
		now() - Number(t) <= 120 &&
		matches(s, mac(env, "challenge", v.gateway, v.device, t + "." + n))
	);
}
export function identity(env: Env, v: Enrollment) {
	const id = mac(env, "id", v.gateway, v.device, v.keyId);
	return id + "." + mac(env, "send", v.gateway, v.device, id);
}
// The ledger identity stays stable across rotations. Only the challenge-specific grant leaves the Worker.
export function grant(env: Env, v: Enrollment) {
	const id = mac(env, "rotation", v.gateway, v.device, v.keyId, v.challenge);
	return id + "." + mac(env, "send", v.gateway, v.device, id);
}
export function allowed(env: Env, gateway: string, v: Pick<Command, "device" | "subscription">) {
	if (!valid(v.subscription, 129)) {
		return false;
	}
	const [id, s] = v.subscription.split(".");
	return hex(id) && matches(s, mac(env, "send", gateway, v.device, id));
}
export async function signed(pub: string, sig: string, body: string) {
	if (!hex(pub) || !valid(sig, 128) || !/^[a-f0-9]{128}$/.test(sig)) {
		return false;
	}
	const k = await crypto.subtle.importKey("raw", Buffer.from(pub, "hex"), "Ed25519", false, [
		"verify",
	]);
	return crypto.subtle.verify("Ed25519", k, Buffer.from(sig, "hex"), Buffer.from(body));
}
const app = (env: Env) => ({
	bundleIdentifier: env.APNS_BUNDLE_ID,
	teamIdentifier: env.APNS_TEAM_ID,
});
export async function attest(env: Env, v: Enrollment, body: string, proof: string) {
	if (v.keyId === "simulator") {
		// This isolated dev service accepts only a short-lived, pre-authorized simulator public key.
		if (env.APNS_ENVIRONMENT !== "sandbox") {
			throw Error("sim");
		}
		const [pub, until, gateway] = env.SIMULATOR.split(".");
		if (
			gateway !== v.gateway ||
			!(Number(until) > now() && Number(until) <= now() + 3600) ||
			!(await signed(pub, proof, body))
		) {
			throw Error("sim");
		}
		return "simulator";
	}
	if (!/^[A-Za-z0-9+/]{43}=$/.test(v.keyId)) {
		throw Error("key");
	}
	const result = verifyAttestation({
		...app(env),
		challenge: body,
		keyId: v.keyId,
		attestation: Buffer.from(proof, "base64"),
		allowDevelopmentEnvironment: env.APNS_ENVIRONMENT === "sandbox",
	});
	if (result.environment !== (env.APNS_ENVIRONMENT === "sandbox" ? "development" : "production")) {
		throw Error("attest environment");
	}
	return result.publicKey;
}
export function assertion(
	env: Env,
	publicKey: string,
	signCount: number,
	payload: string,
	proof: string,
) {
	return verifyAssertion({
		...app(env),
		publicKey,
		signCount,
		payload,
		assertion: Buffer.from(proof, "base64"),
	}).signCount;
}
export function seal(env: Env, id: string, data: Binding) {
	const iv = randomBytes(12),
		cipher = createCipheriv("aes-256-gcm", key(env.VAULT_KEY), iv);
	cipher.setAAD(Buffer.from(env.APNS_ENVIRONMENT === "production" ? "production:" + id : id));
	return Buffer.concat([
		iv,
		cipher.update(Buffer.from(JSON.stringify(data))),
		cipher.final(),
		cipher.getAuthTag(),
	]).toString("base64");
}
export function openBinding(env: Env, id: string, value: string): Binding {
	const b = Buffer.from(value, "base64"),
		cipher = createDecipheriv("aes-256-gcm", key(env.VAULT_KEY), b.subarray(0, 12));
	cipher.setAAD(Buffer.from(env.APNS_ENVIRONMENT === "production" ? "production:" + id : id));
	cipher.setAuthTag(b.subarray(-16));
	const data: unknown = JSON.parse(
		Buffer.concat([cipher.update(b.subarray(12, -16)), cipher.final()]).toString(),
	);
	if (!binding(data)) {
		throw Error("binding");
	}
	return data;
}

export function matchesEnvironment(env: Env, value: unknown) {
	return (
		value === env.APNS_ENVIRONMENT || (value === undefined && env.APNS_ENVIRONMENT === "sandbox")
	);
}
export function vaultName(env: Env, gateway: string) {
	return env.APNS_ENVIRONMENT === "production" ? "production:" + gateway : gateway;
}
