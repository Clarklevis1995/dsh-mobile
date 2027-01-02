import { Buffer } from "node:buffer";
import {
	record,
	matchesEnvironment,
	vaultName,
	allowed,
	attest,
	challenge,
	command,
	current,
	enrollment,
	grant,
	hash,
	hex,
	signed,
} from "./auth.ts";

export { GatewayVault } from "./vault.ts";

const reply = (status: number, data?: object) =>
	new Response(data ? JSON.stringify(data) : null, {
		status,
		headers: { "Cache-Control": "no-store", "Content-Type": "application/json" },
	});
async function read(request: Request, limit: number) {
	if (!request.body || Number(request.headers.get("content-length")) > limit) {
		return;
	}
	const reader = request.body.getReader(),
		buf = new Uint8Array(limit);
	let used = 0;
	for (;;) {
		const chunk: ReadableStreamReadResult<unknown> = await reader.read();
		if (chunk.done) {
			break;
		}
		if (!ArrayBuffer.isView(chunk.value) || used + chunk.value.byteLength > limit) {
			await reader.cancel();
			return;
		}
		buf.set(
			new Uint8Array(chunk.value.buffer, chunk.value.byteOffset, chunk.value.byteLength),
			used,
		);
		used += chunk.value.byteLength;
	}
	return new TextDecoder("utf-8", { fatal: true }).decode(buf.subarray(0, used));
}
export default {
	async fetch(request, env, ctx) {
		const url = new URL(request.url),
			route = url.pathname;
		if (
			(env.APNS_ENVIRONMENT === "production"
				? url.hostname !== "push.whaleness.cc" || env.APNS_BUNDLE_ID !== "com.lichaofan.dshmobile"
				: env.APNS_ENVIRONMENT !== "sandbox" ||
					url.hostname !== "push-dev.whaleness.cc" ||
					env.APNS_BUNDLE_ID === "com.lichaofan.dshmobile") ||
			request.method !== "POST" ||
			url.search ||
			!["/v2/challenge", "/v2/register", "/v2/push"].includes(route)
		) {
			return reply(404);
		}
		const key = request.headers.get("CF-Connecting-IP") ?? "local";
		if (
			!(await env.EDGE.limit({ key })).success ||
			(route !== "/v2/push" && !(await env.ENROLL.limit({ key })).success)
		) {
			return reply(429);
		}
		const vault = (id: string) => ctx.exports.GatewayVault.getByName(vaultName(env, id));
		try {
			const body = await read(request, route === "/v2/register" ? 32_768 : 4096);
			if (!body) {
				return reply(413);
			}
			if (route === "/v2/push") {
				const pub = request.headers.get("x-push-key"),
					sig = request.headers.get("x-push-signature");
				if (!hex(pub) || !sig) {
					return reply(401);
				}
				const v: unknown = JSON.parse(body),
					gateway = hash(Buffer.from(pub, "hex"));
				if (!command(v) || !matchesEnvironment(env, v.apnsEnvironment)) {
					return reply(400);
				}
				if (!allowed(env, gateway, v) || !(await signed(pub, sig, body))) {
					return reply(401);
				}
				return reply(await vault(gateway).execute(gateway, v));
			}
			const data: unknown = JSON.parse(body);
			if (!record(data)) {
				return reply(400);
			}
			if (route === "/v2/challenge") {
				const { gateway, device } = data;
				if (!matchesEnvironment(env, data.apnsEnvironment) || !hex(gateway) || !hex(device)) {
					return reply(400);
				}
				return reply(200, { challenge: challenge(env, gateway, device) });
			}
			const { payload, proof } = data;
			if (
				typeof payload !== "string" ||
				payload.length > 4096 ||
				typeof proof !== "string" ||
				!proof
			) {
				return reply(400);
			}
			const v: unknown = JSON.parse(payload);
			if (!enrollment(v) || !matchesEnvironment(env, v.apnsEnvironment) || !current(env, v)) {
				return reply(401);
			}
			const subscription = grant(env, v);
			let publicKey: string | undefined;
			if (v.subscription === undefined) {
				try {
					publicKey = await attest(env, v, payload, proof);
				} catch {
					return reply(401);
				}
			} else if (
				!allowed(env, v.gateway, { device: v.device, subscription: v.subscription }) ||
				v.keyId === "simulator"
			) {
				return reply(401);
			}
			const result = await vault(v.gateway).register(payload, proof, publicKey);
			return result === 200 ? reply(200, { subscription }) : reply(result);
		} catch (error) {
			return reply(error instanceof SyntaxError ? 400 : 503);
		}
	},
} satisfies ExportedHandler<Env>;
