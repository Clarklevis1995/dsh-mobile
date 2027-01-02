import { generateKeyPairSync, randomBytes } from "node:crypto";
Object.assign(process.env, {
	MAC_KEY: randomBytes(32).toString("hex"),
	VAULT_KEY: randomBytes(32).toString("hex"),
	SIMULATOR: "disabled",
	APNS_TEAM_ID: "TESTTEAM01",
	APNS_KEY_ID: "TESTKEY001",
	APNS_BUNDLE_ID: "test.bundle",
	APNS_PRIVATE_KEY: generateKeyPairSync("ec", { namedCurve: "P-256" }).privateKey.export({
		type: "pkcs8",
		format: "pem",
	}),
});
import { cloudflareTest } from "@cloudflare/vitest-plugin";
import { defineConfig } from "vite-plus";

export default defineConfig({
	plugins: [cloudflareTest({ config: true })],
});
