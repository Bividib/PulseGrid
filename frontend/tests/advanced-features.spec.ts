import { expect, test } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";

const clusterId = "10000000-0000-0000-0000-000000000001";
const workerId = "20000000-0000-0000-0000-000000000001";
const now = "2026-07-16T14:00:00Z";
const user = { id: "00000000-0000-0000-0000-000000000010", displayName: "Employee", email: "employee@example.test", avatarUrl: null };
const cluster = { clusterId, name: "Europe", region: "eu", status: "HEALTHY", totalCpu: 6, availableCpu: 4, totalMemoryMb: 6144, availableMemoryMb: 4096, queueDepth: 0, healthyWorkerCount: 3, runningAttemptCount: 0, workerCount: 3, lastCapacityReportAt: now, capacityStale: false, tags: {} };
const worker = { workerId, clusterId, workerName: "worker-eu-a", region: "eu", status: "READY", stale: false, busy: false, totalCpu: 2, availableCpu: 2, totalMemoryMb: 2048, availableMemoryMb: 2048, workerSessionId: "90000000-0000-0000-0000-000000000001", heartbeatSequence: 12, observedAt: now, tags: {} };

async function mockAuthenticatedUser(page: import("@playwright/test").Page) {
  await page.routeWebSocket("**/ws", socket => socket.close());
  const writes: Array<{ method: string; path: string; body: string | null }> = [];
  let workerStatus = "READY";
  let restartReads = -1;
  await page.route("**/api/**", async route => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    if (!path.startsWith("/api/")) return route.fallback();
    if (request.method() !== "GET") writes.push({ method: request.method(), path, body: request.postData() });
    if (path === "/api/auth/me") return route.fulfill({ json: user });
    if (path === "/api/auth/csrf") return route.fulfill({ json: { headerName: "X-CSRF-TOKEN", token: "test-csrf" } });
    if (path === "/api/dashboard/summary") return route.fulfill({ json: { totalJobs: 0, activeJobs: 0, queuedJobs: 0, terminalJobs: 0, healthyClusters: 1, totalClusters: 1, healthyWorkers: 1, totalWorkers: 1, generatedAt: now } });
    if (path === "/api/administration/broker-status") return route.fulfill({ json: brokerStatus(now) });
    if (path === "/api/notifications") return route.fulfill({ json: { items: [], page: 0, size: 20, totalItems: 0, totalPages: 0, unreadCount: 0 } });
    if (path === "/api/notification-preferences") return route.fulfill({ json: { succeeded: true, failed: true, retrying: true, cancelled: true, administrativeOperations: true } });
    if (path === "/api/settings") return route.fulfill({ json: { defaultPreferredRegion: null, defaultRegionMode: "ANY", defaultTimeoutSeconds: 60, defaultMaxRetries: 1, theme: request.method() === "PUT" ? JSON.parse(request.postData() ?? "{}").theme : "system" } });
    if (path === "/api/profile") return route.fulfill({ json: user });
    if (path === "/api/scheduler/policies") return route.fulfill({ json: { job: { active: "fifo", available: ["fifo"] }, cluster: { active: "best-fit", available: ["best-fit"] }, local: { active: "least-loaded", available: ["least-loaded"] } } });
    if (path === "/api/administration/scheduler-policies") return route.fulfill({ json: { revision: 1, jobPolicy: "fifo", clusterPolicy: "best-fit", localPolicy: "least-loaded", updatedAt: now } });
    if (path === `/api/clusters/${clusterId}/drain`) return route.fulfill({ json: { id: crypto.randomUUID(), operationType: "CLUSTER_DRAIN", targetType: "cluster", targetId: clusterId, state: "SUCCEEDED", requestedAt: now, finishedAt: now, safeResult: "Cluster is drained with no active attempts." } });
    if (path === `/api/workers/${workerId}/restart`) { workerStatus = "RESTART_QUEUED"; restartReads = 0; return route.fulfill({ json: { id: crypto.randomUUID(), operationType: "WORKER_RESTART", targetType: "worker", targetId: workerId, state: "RUNNING", requestedAt: now, safeResult: "Restart command accepted; waiting for a new worker session and fresh heartbeat." } }); }
    if (path === `/api/clusters/${clusterId}/workers`) return route.fulfill({ json: [worker] });
    if (path === `/api/clusters/${clusterId}/jobs`) return route.fulfill({ json: { items: [], page: 0, size: 10, totalItems: 0, totalPages: 0, sort: "createdAt,desc" } });
    if (path === `/api/clusters/${clusterId}`) return route.fulfill({ json: cluster });
    if (path === `/api/workers/${workerId}`) {
      if (restartReads >= 0) { workerStatus = restartReads === 0 ? "RESTART_QUEUED" : restartReads === 1 ? "RESTARTING" : "READY"; restartReads++; }
      return route.fulfill({ json: { ...worker, status: workerStatus } });
    }
    if (path === "/api/clusters") return route.fulfill({ json: [cluster] });
    if (path === "/api/workers") return route.fulfill({ json: [{ ...worker, status: workerStatus }] });
    if (path === "/api/broker/queues") return route.fulfill({ json: { items: [
      { name: "q.pulsegrid.cluster.am", depth: 0, consumers: 1, type: "Application", state: "ACTIVE", deliveryIncident: false },
      { name: "q.pulsegrid.dlq", depth: 1, consumers: 0, type: "Delivery incidents", state: "MANUAL_REVIEW", deliveryIncident: true }
    ], brokerManagerUrl: "http://localhost:8081", generatedAt: now } });
    if (path.includes("/api/broker/queues/q.pulsegrid.dlq/messages/detail")) return route.fulfill({ json: brokerMessage() });
    if (path.includes("/api/broker/queues/q.pulsegrid.dlq/messages/retry")) return route.fulfill({ json: { status: "SUCCEEDED", message: "Delivery was retried successfully.", manualCleanupRequired: false } });
    if (path.includes("/api/broker/queues/q.pulsegrid.dlq/messages") && request.method() === "DELETE") return route.fulfill({ json: { status: "SUCCEEDED", message: "The broker message was permanently deleted.", manualCleanupRequired: false } });
    if (path.includes("/api/broker/queues/q.pulsegrid.dlq/messages")) return route.fulfill({ json: { items: [brokerMessage()], page: 0, size: 20, totalItems: 1, totalPages: 1, truncated: false } });
    if (path === "/api/administration/metrics") return route.fulfill({ json: { scopeType: "cluster", scopeId: clusterId, metric: "cpu_used", resolutionSeconds: 60, from: "2026-07-16T13:00:00Z", to: now, points: [{ at: "2026-07-16T13:58:00Z", value: 1, samples: 1 }, { at: "2026-07-16T13:59:00Z", value: 2, samples: 1 }] } });
    return route.fulfill({ status: 404, json: { code: "resource.not_found", message: "Not found" } });
  });
  return writes;
}

function brokerMessage() {
  return { messageId: "ID:MSG:test-1", correlationId: "corr_test", currentQueue: "q.pulsegrid.dlq", originalDestination: "q.pulsegrid.cluster.am", destination: "q.pulsegrid.cluster.am", messageType: "command.worker.run-attempt", receivedAt: now, deliveryCount: 3, payloadSize: 186, payload: JSON.stringify({ eventType: "command.worker.run-attempt", jobId: "30000000-0000-0000-0000-000000000001", attemptId: "40000000-0000-0000-0000-000000000001", payload: { command: "run-attempt" } }), jsonPayload: true, jobId: "30000000-0000-0000-0000-000000000001", attemptId: "40000000-0000-0000-0000-000000000001", worker: "worker-am-a", region: "am", properties: {}, state: "QUARANTINED", retryAllowed: true, retryReason: "Live PostgreSQL state still matches this command.", suggestedDestination: "q.pulsegrid.cluster.am" };
}

test("every authenticated user can invoke durable topology controls", async ({ page }) => {
  const writes = await mockAuthenticatedUser(page);
  page.on("dialog", dialog => dialog.accept());
  await page.goto(`/#/clusters/${clusterId}`);
  await page.getByRole("button", { name: "Drain Cluster" }).click();
  await expect(page.getByText("Cluster is drained with no active attempts.", { exact: true })).toBeVisible();
  await page.goto(`/#/workers/${workerId}`);
  await page.getByRole("button", { name: "Restart worker" }).click();
  await expect(page.getByRole("alertdialog", { name: "Restart this worker?" })).toBeVisible();
  await page.getByRole("button", { name: "Confirm" }).click();
  await expect(page.getByText("Worker is restart queued. This page updates automatically.", { exact: true })).toBeVisible();
  await expect(page.getByText("RESTARTING", { exact: true })).toBeVisible();
  await expect(page.getByText("READY", { exact: true })).toBeVisible();
  await expect(page.getByText("Worker restarted and is ready.", { exact: true })).toBeVisible();
  await expect(page.getByText("Restart count", { exact: true })).toHaveCount(0);
  await expect(page).toHaveScreenshot("operator-worker-detail.png", { animations: "disabled", caret: "hide", fullPage: true });
  await page.getByRole("button", { name: "Configuration" }).click();
  await expect(page.getByText("Accept new jobs", { exact: true })).toHaveCount(0);
  expect(writes.map(write => `${write.method} ${write.path}`)).toContain(`POST /api/clusters/${clusterId}/drain`);
  expect(writes.map(write => `${write.method} ${write.path}`)).toContain(`POST /api/workers/${workerId}/restart`);
});

test("authenticated-user settings preserve the fixed light theme", async ({ page }) => {
  const writes = await mockAuthenticatedUser(page);
  await page.goto("/#/settings");
  await expect(page.getByRole("heading", { name: "Appearance" })).toBeVisible();
  await expect(page.getByRole("radio", { name: "Light" })).toHaveAttribute("aria-checked", "true");
  await expect(page.locator("html")).toHaveAttribute("data-theme", "light");
  const appearance = page.locator("section.settings-card").filter({ has: page.getByRole("heading", { name: "Appearance" }) });
  await appearance.getByRole("button", { name: "Save changes" }).click();
  await expect(appearance.getByText("Saved", { exact: true })).toBeVisible();
  const settingsWrite = writes.find(write => write.method === "PUT" && write.path === "/api/settings");
  expect(JSON.parse(settingsWrite?.body ?? "{}").theme).toBe("light");
  const serious = (await new AxeBuilder({ page }).analyze()).violations.filter(violation => ["serious", "critical"].includes(violation.impact ?? ""));
  expect(serious).toEqual([]);
});

test("broker status card matches the settings reference", async ({ page }) => {
  await mockAuthenticatedUser(page);
  await page.goto("/#/settings");
  const broker = page.locator("section.broker-status-card");
  await expect(broker.getByText("Broker status", { exact: true })).toBeVisible();
  await expect(broker.getByText("pulsegrid · Up", { exact: true })).toBeVisible();
  await expect(broker.getByText("3", { exact: true })).toBeVisible();
  await expect(broker.getByText("0", { exact: true })).toBeVisible();
  await expect(broker.getByRole("link", { name: /Open Solace Broker Manager/ })).toHaveAttribute("href", "http://localhost:8081");
  await expect(broker).toHaveScreenshot("broker-status-card.png", { animations: "disabled", caret: "hide", mask: [broker.locator(".broker-header-actions small")] });
  await expect(page).toHaveScreenshot("settings-page.png", { animations: "disabled", caret: "hide", fullPage: true, mask: [broker.locator(".broker-header-actions small")] });
});

test("broker message browsing exposes only the agreed triage workflow", async ({ page }) => {
  const writes = await mockAuthenticatedUser(page);
  await page.goto("/#/broker");
  await expect(page.getByRole("heading", { name: "Message Broker" })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "Received" })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "Message type" })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "Original destination" })).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "Payload" })).toBeVisible();
  await expect(page.getByRole("tab", { name: "Overview" })).toBeVisible();
  await expect(page.getByRole("tab", { name: "Payload" })).toBeVisible();
  await page.getByRole("button", { name: "Clear selected message" }).click();
  await expect(page.getByRole("heading", { name: "Select a message" })).toBeVisible();
  await expect(page.getByRole("tab", { name: "Overview" })).toHaveCount(0);
  await page.getByRole("button", { name: /Inspect command\.worker\.run-attempt/ }).click();
  await expect(page.getByRole("tab", { name: "Overview" })).toBeVisible();
  await expect(page.getByRole("tab", { name: "Headers" })).toHaveCount(0);
  await expect(page.getByText("Related activity", { exact: true })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Copy IDs", exact: true })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Open Broker Manager" })).toHaveAttribute("href", "http://localhost:8081");
  await page.getByRole("tab", { name: "Payload" }).click();
  await expect(page.getByText('"command": "run-attempt"', { exact: false })).toBeVisible();
  await page.getByRole("button", { name: "Copy", exact: true }).click();
  await expect(page.getByRole("button", { name: "Copied", exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Retry delivery" }).click();
  await expect(page.getByRole("dialog", { name: "Retry delivery" })).toBeVisible();
  await page.getByRole("dialog", { name: "Retry delivery" }).getByRole("button", { name: "Retry delivery" }).click();
  await expect(page.locator(".broker-feedback")).toContainText("Delivery was retried successfully.");
  expect(writes.map(write => `${write.method} ${write.path}`)).toContain("POST /api/broker/queues/q.pulsegrid.dlq/messages/retry");
  await page.getByRole("button", { name: "Delete permanently" }).click();
  const deleteDialog = page.getByRole("alertdialog", { name: "Delete message permanently" });
  await expect(deleteDialog.getByRole("button", { name: "Delete permanently" })).toBeDisabled();
  await deleteDialog.getByRole("checkbox").check();
  await deleteDialog.getByRole("button", { name: "Delete permanently" }).click();
  await expect(page.locator(".broker-feedback")).toContainText("permanently deleted");
  await expect(page.getByRole("heading", { name: "Select a message" })).toBeVisible();
  expect(writes.map(write => `${write.method} ${write.path}`)).toContain("DELETE /api/broker/queues/q.pulsegrid.dlq/messages");
  const serious = (await new AxeBuilder({ page }).analyze()).violations.filter(violation => ["serious", "critical"].includes(violation.impact ?? ""));
  expect(serious).toEqual([]);
});

test("every settings control persists independently and diagnostics refresh", async ({ page }) => {
  await page.routeWebSocket("**/ws", socket => socket.close());
  let currentUser = { ...user };
  let settings = { defaultPreferredRegion: null as string | null, defaultRegionMode: "ANY", defaultTimeoutSeconds: 60, defaultMaxRetries: 1, theme: "light" };
  let preferences = { succeeded: true, failed: true, retrying: true, cancelled: true, administrativeOperations: true };
  let runtime = { revision: 1, jobPolicy: "fifo", clusterPolicy: "best-fit", localPolicy: "least-loaded", updatedAt: now };
  let brokerReads = 0;
  await page.route("**/api/**", async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (!path.startsWith("/api/")) return route.fallback();
    if (path === "/api/auth/me") return route.fulfill({ json: currentUser });
    if (path === "/api/auth/csrf") return route.fulfill({ json: { headerName: "X-CSRF-TOKEN", token: "test-csrf" } });
    if (path === "/api/settings") {
      if (request.method() === "PUT") settings = JSON.parse(request.postData() ?? "{}");
      return route.fulfill({ json: settings });
    }
    if (path === "/api/profile") {
      currentUser = { ...currentUser, displayName: JSON.parse(request.postData() ?? "{}").displayName };
      return route.fulfill({ json: currentUser });
    }
    if (path === "/api/notification-preferences") {
      if (request.method() === "PUT") preferences = JSON.parse(request.postData() ?? "{}");
      return route.fulfill({ json: preferences });
    }
    if (path === "/api/administration/scheduler-policies") {
      if (request.method() === "PUT") runtime = { ...JSON.parse(request.postData() ?? "{}"), revision: runtime.revision + 1, updatedAt: now };
      return route.fulfill({ json: runtime });
    }
    if (path === "/api/administration/broker-status") {
      brokerReads += 1;
      return route.fulfill({ json: brokerStatus(new Date(Date.parse(now) + brokerReads * 1000).toISOString()) });
    }
    if (path === "/api/clusters") return route.fulfill({ json: [cluster] });
    if (path === "/api/workers") return route.fulfill({ json: [worker] });
    if (path === "/api/notifications") return route.fulfill({ json: { items: [], page: 0, size: 20, totalItems: 0, totalPages: 0, unreadCount: 0 } });
    return route.fulfill({ status: 404, json: { message: "Not found" } });
  });

  await page.goto("/#/settings");
  const card = (name: string) => page.locator("section.settings-card").filter({ has: page.getByRole("heading", { name }) });

  const profile = card("Profile");
  await profile.getByLabel("Display name").fill("Verified Employee");
  await profile.getByRole("button", { name: "Save changes" }).click();
  await expect(profile.getByText("Saved", { exact: true })).toBeVisible();

  const defaults = card("Job defaults");
  await defaults.getByLabel("Region mode").selectOption("PREFER");
  await defaults.getByLabel("Preferred region").selectOption("eu");
  await defaults.getByLabel("Timeout (seconds)").fill("90");
  await defaults.getByLabel("Maximum retries").fill("2");
  await defaults.getByRole("button", { name: "Save changes" }).click();
  await expect(defaults.getByText("Saved", { exact: true })).toBeVisible();

  await defaults.getByLabel("Timeout (seconds)").fill("999");
  const appearance = card("Appearance");
  await appearance.getByRole("radio", { name: "Dark" }).click();
  await appearance.getByRole("button", { name: "Save changes" }).click();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");

  const notificationCard = card("Notifications");
  await notificationCard.getByRole("checkbox", { name: "Failed or timed-out jobs" }).uncheck();
  await notificationCard.getByRole("checkbox", { name: "Cancelled jobs" }).uncheck();
  await notificationCard.getByRole("button", { name: "Save preferences" }).click();
  await expect(notificationCard.getByText("Saved", { exact: true })).toBeVisible();

  const scheduler = card("Runtime scheduler policies");
  await scheduler.getByLabel("Job selection").selectOption("priority-aging");
  await scheduler.getByLabel("Cluster selection").selectOption("spread");
  await scheduler.getByLabel("Local placement").selectOption("spread");
  await scheduler.getByRole("button", { name: "Apply policies" }).click();
  await expect(scheduler.getByText("Applied", { exact: true })).toBeVisible();

  const broker = card("Broker status");
  await expect(broker.getByText("Connected", { exact: true })).toBeVisible();
  await expect(broker.getByText("7 / 7", { exact: true })).toBeVisible();
  await expect(broker.getByText("Messages received by the PulseGrid VPN.")).toHaveCount(0);
  const readsBeforeRefresh = brokerReads;
  await broker.getByRole("button", { name: "Refresh" }).click();
  await expect.poll(() => brokerReads).toBeGreaterThan(readsBeforeRefresh);

  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
  await expect(card("Profile").getByLabel("Display name")).toHaveValue("Verified Employee");
  await expect(card("Job defaults").getByLabel("Region mode")).toHaveValue("PREFER");
  await expect(card("Job defaults").getByLabel("Preferred region")).toHaveValue("eu");
  await expect(card("Job defaults").getByLabel("Timeout (seconds)")).toHaveValue("90");
  await expect(card("Job defaults").getByLabel("Maximum retries")).toHaveValue("2");
  await expect(card("Notifications").getByRole("checkbox", { name: "Failed or timed-out jobs" })).not.toBeChecked();
  await expect(card("Notifications").getByRole("checkbox", { name: "Cancelled jobs" })).not.toBeChecked();
  await expect(card("Runtime scheduler policies").getByLabel("Job selection")).toHaveValue("priority-aging");
  await expect(card("Runtime scheduler policies").getByLabel("Local placement")).toHaveValue("spread");
  const serious = (await new AxeBuilder({ page }).analyze()).violations.filter(violation => ["serious", "critical"].includes(violation.impact ?? ""));
  expect(serious).toEqual([]);
});

function brokerStatus(updatedAt: string) {
  return { health: "HEALTHY", connection: "CONNECTED", messageVpn: "pulsegrid", vpnState: "up", ingressRate: 8.4, egressRate: 8.1, queuedMessages: 3, deliveryIncidents: 0, connectedConsumers: 7, expectedConsumers: 7, uptimeSeconds: 310_760, generatedAt: updatedAt, lastSuccessfulAt: updatedAt, stale: false, brokerManagerUrl: "http://localhost:8081" };
}
