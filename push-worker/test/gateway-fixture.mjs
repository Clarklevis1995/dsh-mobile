import { setTimeout as sleep } from "node:timers/promises";
export function attach({
	plugin,
	createTestConnection,
	deviceFile,
	server,
	port,
	listeners,
	lanHost,
}) {
	let dispose;
	plugin.apply(
		{
			webServer: {
				port,
				register(route) {
					server.on("request", route.handler);
					return () => server.off("request", route.handler);
				},
				registerUpgrade(route) {
					server.on("upgrade", route.handler);
					return () => server.off("upgrade", route.handler);
				},
			},
			connection: createTestConnection(),
			typertGateway: {
				async invoke() {
					return { items: [] };
				},
				async stream(request) {
					return (async function* () {
						yield {
							type: "baseline",
							value:
								request.namespace === "workspace"
									? { items: [], archivedSessionIds: [] }
									: { projections: {} },
						};
						while (!request.signal.aborted) {
							await sleep(10);
						}
					})();
				},
			},
			agentDefaultModel: { currentSelection: () => ({ provider: "test", model: "fixture" }) },
			on(name, handler) {
				listeners[name] = handler;
				return () => {};
			},
			effect(factory) {
				dispose = factory();
			},
		},
		{
			deviceFile,
			requireAuth: true,
			gatewayEnabled: true,
			...(lanHost ? { lanEnabled: true, lanHost, lanPort: 0 } : null),
		},
	);
	return dispose;
}
