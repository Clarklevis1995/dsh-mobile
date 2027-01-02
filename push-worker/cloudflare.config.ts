import { bindings, defineConfig, exports } from "cf/config";
import * as entrypoint from "./src/index.ts" with { type: "cf-worker" };
// Vite can use "production" for ordinary builds. Only the dedicated mode selects the live service.
export default defineConfig(({ mode }) => {
	const production = mode === "apns-production";
	return {
		worker: {
			name: production ? "whaleness-push-production" : "whaleness-push-dev",
			compatibilityDate: "2026-12-31",
			compatibilityFlags: ["nodejs_compat"],
			entrypoint,
			workersDev: false,
			previewUrls: false,
			domains: [production ? "push.whaleness.cc" : "push-dev.whaleness.cc"],
			observability: { enabled: false, traces: { enabled: false } },
			exports: { GatewayVault: exports.durableObject({ storage: "sqlite" }) },
			env: {
				APNS_ENVIRONMENT: bindings.text(production ? "production" : "sandbox"),
				EDGE: bindings.rateLimit({
					namespace: production ? "2203" : "2103",
					simple: { limit: 120, period: 60 },
				}),
				ENROLL: bindings.rateLimit({
					namespace: production ? "2204" : "2104",
					simple: { limit: 20, period: 60 },
				}),
				MAC_KEY: bindings.secret(),
				VAULT_KEY: bindings.secret(),
				SIMULATOR: production ? bindings.text("disabled") : bindings.secret(),
				APNS_TEAM_ID: bindings.secret(),
				APNS_KEY_ID: bindings.secret(),
				APNS_BUNDLE_ID: bindings.secret(),
				APNS_PRIVATE_KEY: bindings.secret(),
			},
		},
	};
});
