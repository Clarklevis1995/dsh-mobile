import { env, exports as workers } from "cloudflare:workers";
import { expect, it, vi } from "vite-plus/test";
import {
	allowed,
	attest,
	challenge,
	current,
	grant,
	matchesEnvironment,
	now,
	openBinding,
	seal,
	vaultName,
} from "../src/auth.ts";
import type { Binding, Command, Enrollment } from "../src/auth.ts";
import { submit } from "../src/apns.ts";

// Deliberately reuse the same test secrets. Domain separation must still hold.
const production: Env = {
	...env,
	APNS_ENVIRONMENT: "production",
	APNS_BUNDLE_ID: "com.lichaofan.dshmobile",
};
const device = "aa".repeat(32),
	gateway = "bb".repeat(32);
const snapshot: Binding = {
	type: "push-register",
	deviceToken: "cc".repeat(32),
	profileId: "profile",
	scope: "all",
};
const v: Enrollment = {
	gateway,
	device,
	snapshot,
	challenge: challenge(env, gateway, device),
	keyId: "simulator",
};
const cmd: Command = {
	op: "send",
	sessionId: "session",
	eventId: "1",
	event: "question",
	nonce: device,
	timestamp: now(),
	subscription: grant(env, v),
	device,
};
it("isolates identities, challenges, grants, encrypted tokens and the replay database", () => {
	expect(env.APNS_ENVIRONMENT).toBe("sandbox");
	expect(vaultName(env, gateway)).toBe(gateway);
	expect(vaultName(production, gateway)).not.toBe(gateway);
	expect(current(production, v)).toBe(false);
	expect(current(env, { ...v, challenge: challenge(production, gateway, device) })).toBe(false);
	expect(allowed(production, gateway, cmd)).toBe(false);
	const live = { ...cmd, subscription: grant(production, v) };
	expect(allowed(env, gateway, live)).toBe(false);
	expect(allowed(production, gateway, live)).toBe(true);
	const box = seal(env, "same", snapshot);
	expect(() => openBinding(production, "same", box)).toThrow();
	expect(matchesEnvironment(env, undefined)).toBe(true);
	expect(matchesEnvironment(production, undefined)).toBe(false);
	expect(matchesEnvironment(production, "sandbox")).toBe(false);
	expect(matchesEnvironment(env, "production")).toBe(false);
});
it("rejects the production host on sandbox, and simulation on production", async () => {
	const res = await workers.default.fetch("https://push.whaleness.cc/v2/challenge", {
		method: "POST",
		body: JSON.stringify({ gateway, device }),
	});
	expect(res.status).toBe(404);
	const wrong = await workers.default.fetch("https://push-dev.whaleness.cc/v2/challenge", {
		method: "POST",
		body: JSON.stringify({ gateway, device, apnsEnvironment: "production" }),
	});
	expect(wrong.status).toBe(400);
	await expect(attest(production, v, "data", "signature")).rejects.toThrow("sim");
});
it("uses the matching APNs host for alerts and live activities without real network calls", async () => {
	const post = vi.fn(
		async (_input: RequestInfo | URL, _init?: RequestInit) => new Response(null, { status: 200 }),
	);
	for (const config of [env, production]) {
		for (const activity of [false, true]) {
			const notice = {
				...cmd,
				gatewayId: gateway,
				profileId: "profile",
				deviceToken: "dd".repeat(32),
				activityToken: "ee".repeat(32),
			};
			await submit(notice, "jwt", config.APNS_BUNDLE_ID, activity, post, config.APNS_ENVIRONMENT);
			const call = post.mock.calls.at(-1);
			const host = config === production ? "api.push.apple.com" : "api.sandbox.push.apple.com";
			expect(call?.[0]).toBe(
				"https://" + host + "/3/device/" + (activity ? notice.activityToken : notice.deviceToken),
			);
			expect(new Headers(call?.[1]?.headers).get("apns-topic")).toBe(
				config.APNS_BUNDLE_ID + (activity ? ".push-type.liveactivity" : ""),
			);
		}
	}
});
