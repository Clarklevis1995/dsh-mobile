// Explicit opt-in. Only the isolated test session is sent to the sandbox Worker.
import { attach } from "./gateway-fixture.mjs";
import assert from "node:assert/strict";
import { spawn, execFileSync } from "node:child_process";
import { createRequire } from "node:module";
import { link, mkdtemp, rm, readFile, writeFile, open } from "node:fs/promises";
import { networkInterfaces, tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { once } from "node:events";
import http, { createServer } from "node:http";
import { mock } from "node:test";

const target = process.argv[2];
const physical = process.env.DSH_TEST_PHYSICAL === "1";
const background = process.env.DSH_TEST_BACKGROUND === "1";
const activate = (bundle) => {
	execFileSync("xcrun", ["simctl", "launch", target, bundle], {
		stdio: "ignore",
		timeout: 5000,
	});
};
if (physical) {
	assert.match(target ?? "", /^[a-f0-9]{8}-[a-f0-9]{16}$/i);
	assert.ok(process.env.DSH_TEST_LAN_INTERFACE && !background);
} else {
	assert.match(target ?? "", /^[a-f\d-]{36}$/i, "Pass the target simulator UDID");
}
const base = resolve(process.argv[3] ?? "../../dsh-plugin-mobile-gateway");
const { createRegistry } = createRequire(join(base, "package.json"))("./lib/devices.js");
const { createTestConnection } = await import(pathToFileURL(join(base, "test/helpers/peer.mjs")));
const { default: plugin } = await import(pathToFileURL(join(base, "lib/index.mjs")));
const gatewayId = crypto.randomUUID();
const simulatorKeys = process.env.DSH_TEST_V2_DIR;
assert.ok(physical || simulatorKeys);
const endpoint = "https://push-dev.whaleness.cc/v2/push";
const { directPush } = await import(pathToFileURL(join(base, "lib/push-direct.mjs")));
const { pushStore } = await import(pathToFileURL(join(base, "lib/push-store.mjs")));
let relay;
const dir = await mkdtemp(join(tmpdir(), "whaleness-live-"));
const deviceFile = join(dir, "test-devices.json");
const createServerImpl = createServer;
const server = createServer();
const lanInterface = process.env.DSH_TEST_LAN_INTERFACE;
const lanHost =
	lanInterface &&
	networkInterfaces()[lanInterface]?.find((i) => i.family === "IPv4" && !i.internal)?.address;
if (lanInterface) {
	assert.match(lanHost ?? "", /^(?:10\.|192\.168\.|172\.(?:1[6-9]|2\d|3[01])\.)/);
}
let lanServer;
const listeners = {};
const previous = globalThis.fetch;
const results = [];
let dispose;
try {
	await writeFile(
		deviceFile + ".gateway.json",
		JSON.stringify({ version: 1, gatewayId, mode: "persistent" }),
		{ mode: 0o600 },
	);
	{
		if (!physical) {
			await link(join(simulatorKeys, "gateway.pem"), deviceFile + ".push-v2.pem");
		}
		relay = directPush(deviceFile + ".push-v2.pem");
	}
	const registry = createRegistry(deviceFile);
	const paired = registry.claimPairing(
		registry.createPairing("sandbox").code,
		"recovery-test-device",
	);
	server.listen(0, "127.0.0.1");
	await once(server, "listening");
	let port = server.address().port;
	let triggered = false;
	const onUpgrade = (req, socket) => {
		if (req.headers["x-dsh-channel"] !== "control" || triggered) {
			return;
		}
		triggered = true;
		socket.once("close", () => {
			process.stdout.write("Control disconnected\n");
			const controller = new AbortController();
			const agent = { id: session };
			void listeners["user-questions/request"](
				{
					agent,
					questions: [{ id: "q", question: "test", options: [] }],
					signal: controller.signal,
				},
				() => new Promise(() => {}),
			).catch(() => {});
			// A new Web session finishes after disconnect, independently of the tracked activity.
			setTimeout(() => {
				listeners["session/event"](
					{ id: session + "-web" },
					{
						type: "turn/end",
						seq: 1,
						time: Date.now(),
						data: { reason: { kind: "stop" } },
					},
				);
			}, 5500).unref();
			setTimeout(() => {
				controller.abort();
				listeners["session/event"](agent, {
					type: "turn/end",
					seq: 2,
					time: Date.now(),
					data: { reason: { kind: "stop" } },
				});
			}, 8000).unref();
		});
	};
	globalThis.fetch = async (url, init) => {
		assert.equal(url, endpoint);
		const { event, activityToken, sessionId, op, deviceToken, subscription } = JSON.parse(
			init.body,
		);
		{
			assert.equal(deviceToken, undefined);
			assert.equal(activityToken, undefined);
			assert.match(subscription, /^[a-f0-9]{64}\.[a-f0-9]{64}$/);
			if (op === "revoke") {
				return previous(url, init);
			}
		}
		const web = sessionId === session + "-web";
		if (web) {
			assert.equal(event, "completed");
			assert.equal(activityToken, undefined);
		} else {
			assert.equal(sessionId, event === "test" ? "test" : session);
		}
		const response = await previous(url, init);
		if (background && !web && event !== "test" && response.status === 204) {
			const bundle = event === "question" ? "com.apple.Preferences" : "com.example.dshmobile";
			setTimeout(() => activate(bundle), 3000).unref();
		}
		process.stdout.write(
			(web ? "web " : "") + event + " opaque subscription" + " HTTP " + response.status + "\n",
		);
		results.push(response.status);
		return response;
	};
	if (lanHost) {
		// Capture the plugin's own ephemeral LAN listener, without changing its upgrade handler.
		mock.method(http, "createServer", (...args) => {
			lanServer = createServerImpl(...args);
			return lanServer;
		});
	}
	try {
		dispose = attach({
			plugin,
			createTestConnection,
			deviceFile,
			server,
			port,
			listeners,
			lanHost,
		});
	} finally {
		mock.restoreAll();
	}
	if (lanHost) {
		assert.ok(lanServer);
		if (!lanServer.listening) {
			await once(lanServer, "listening");
		}
		assert.equal(lanServer.address().address, lanHost);
		port = lanServer.address().port;
	}
	const session = "apns-sandbox-" + port;
	(lanHost ? lanServer : server).on("upgrade", onUpgrade);
	const log = await open(join(dir, "test.log"), "wx", 0o600);
	const runner = spawn(
		"xcodebuild",
		[
			"-project",
			"DeepSeekHarnessMobile.xcodeproj",
			"-scheme",
			"DeepSeekHarnessMobile",
			"-configuration",
			"Debug",
			"-destination",
			(physical ? "platform=iOS,id=" : "platform=iOS Simulator,id=") + target,
			"IPHONEOS_DEPLOYMENT_TARGET=17.0",
			"-disableAutomaticPackageResolution",
			"-only-testing:DeepSeekHarnessMobileTests/GatewayProtocolTests/testLiveAPNsSandbox",
			"test-without-building",
		],
		{
			cwd: resolve(".."),
			env: {
				...process.env,
				TEST_RUNNER_DSH_APNS_TEST_HOST: gatewayId,
				...(physical ? null : { TEST_RUNNER_DSH_APNS_TEST_SIGNER: join(simulatorKeys, "sim") }),
				TEST_RUNNER_DSH_APNS_TEST_PIN: relay.pin,
				TEST_RUNNER_DSH_APNS_TEST_BACKGROUND: background ? "1" : "0",
				TEST_RUNNER_DSH_APNS_TEST_PORT: String(port),
				...(lanHost ? { TEST_RUNNER_DSH_APNS_TEST_LAN: lanHost } : null),
				TEST_RUNNER_DSH_APNS_TEST_CREDENTIAL: paired.token,
			},
			stdio: ["ignore", log.fd, log.fd],
		},
	);
	const [status] = await once(runner, "exit");
	await log.close();
	const output = await readFile(join(dir, "test.log"), "utf8");
	for (const line of output.split("\n")) {
		if (/Test Case |GatewayProtocolTests.swift:\d+:|error:|\*\* TEST/.test(line)) {
			process.stdout.write(
				line
					.replaceAll(paired.token, "***")
					.replaceAll(/[a-f0-9]{32,}/gi, "***")
					.slice(0, 260) + "\n",
			);
		}
	}
	assert.equal(status, 0);
	assert.deepEqual(results, [204, 204, 204, 204]);
} finally {
	dispose?.();
	mock.restoreAll();
	server.close();
	globalThis.fetch = previous;
	try {
		if (relay) {
			const { records } = pushStore(deviceFile + ".push-v2.enc", relay.pin);
			for (const row of records.values()) {
				const status = await relay.post(
					previous,
					row.device,
					row.subscription,
					undefined,
					undefined,
					row.apnsEnvironment,
				);
				assert.ok(status === 204 || status === 410, "Failed to revoke sandbox registration");
			}
		}
	} finally {
		await rm(dir, { recursive: true, force: true });
	}
}
