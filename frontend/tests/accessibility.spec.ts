import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";

const ids = {
  job: "30000000-0000-0000-0000-000000000001",
  attempt: "40000000-0000-0000-0000-000000000001",
  cluster: "10000000-0000-0000-0000-000000000001",
  worker: "20000000-0000-0000-0000-000000000001",
};
const user = {
  id: "00000000-0000-0000-0000-000000000010",
  displayName: "Ada Lovelace",
  email: "ada@example.test",
  avatarUrl: null,
};
const job = {
  id: ids.job,
  submissionId: "50000000-0000-0000-0000-000000000001",
  name: "Accessible research run",
  image: "alpine:3.20",
  command: "echo complete",
  status: "SUCCEEDED",
  priority: 1,
  preferredRegion: "eu",
  actualRegion: "eu",
  regionMode: "PREFER",
  createdAt: "2026-07-13T12:00:00Z",
  finishedAt: "2026-07-13T12:00:03Z",
  retryCount: 0,
  maxRetries: 1,
  timeoutSeconds: 60,
  requestedCpu: 1,
  requestedMemoryMb: 128,
  requestedVramMb: null,
  redactedEnvironment: { MODE: "safe" },
  sensitiveEnvironmentKeys: [],
  tags: { project: "accessibility" },
  clusterId: ids.cluster,
  clusterName: "Europe Local Cluster",
  workerId: ids.worker,
  workerName: "worker-eu-a",
};
const cluster = {
  clusterId: ids.cluster,
  name: "Europe Local Cluster",
  region: "eu",
  status: "HEALTHY",
  totalCpu: 6,
  totalMemoryMb: 6144,
  availableCpu: 4,
  availableMemoryMb: 4096,
  queueDepth: 0,
  healthyWorkerCount: 1,
  runningAttemptCount: 0,
  workerCount: 1,
  capacityStale: false,
  tags: {},
};
const worker = {
  workerId: ids.worker,
  clusterId: ids.cluster,
  workerName: "worker-eu-a",
  region: "eu",
  status: "HEALTHY",
  stale: false,
  busy: false,
  totalCpu: 2,
  totalMemoryMb: 2048,
  availableCpu: 2,
  availableMemoryMb: 2048,
  tags: {},
};

async function mockPublicApi(page: Page) {
  await page.route((url) => url.pathname.startsWith("/api/"), async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/auth/me") {
      await route.fulfill({ status: 401, json: { code: "auth.required", message: "Required" } });
    } else if (path === "/api/auth/options") {
      await route.fulfill({ json: { password: true, registration: true, google: false, github: false } });
    } else {
      await route.fulfill({ status: 404, json: { code: "not_found", message: "Not found" } });
    }
  });
}

async function mockProtectedApi(page: Page) {
  await page.routeWebSocket("**/ws", (socket) => socket.close());
  await page.route((url) => url.pathname.startsWith("/api/"), async (route) => {
    const path = new URL(route.request().url()).pathname;
    const responses: Record<string, unknown> = {
      "/api/auth/me": user,
      "/api/auth/options": { password: true, registration: true, google: false, github: false },
      "/api/auth/csrf": { headerName: "X-CSRF-TOKEN", token: "accessibility-token" },
      "/api/jobs": { items: [job], page: 0, size: 25, totalItems: 1, totalPages: 1, sort: "createdAt,desc" },
      [`/api/jobs/${ids.job}`]: job,
      [`/api/jobs/${ids.job}/attempts`]: [{
        attemptId: ids.attempt,
        jobId: ids.job,
        attemptNumber: 1,
        status: "SUCCEEDED",
        clusterId: ids.cluster,
        clusterName: cluster.name,
        region: "eu",
        workerId: ids.worker,
        workerName: worker.workerName,
        exitCode: 0,
        stdoutAvailable: true,
        stderrAvailable: true,
        artifactAvailable: true,
      }],
      [`/api/jobs/${ids.job}/events`]: [{
        eventId: "60000000-0000-0000-0000-000000000001",
        jobId: ids.job,
        attemptId: ids.attempt,
        eventType: "attempt.completed.v1",
        payload: { status: "SUCCEEDED" },
        createdAt: "2026-07-13T12:00:03Z",
      }],
      [`/api/jobs/${ids.job}/attempts/${ids.attempt}/logs/stdout`]: { available: true, lines: ["complete"] },
      "/api/clusters": [cluster],
      [`/api/clusters/${ids.cluster}`]: cluster,
      [`/api/clusters/${ids.cluster}/workers`]: [worker],
      "/api/workers": [worker],
      [`/api/workers/${ids.worker}`]: worker,
      "/api/settings": { defaultPreferredRegion: null, defaultRegionMode: "ANY", defaultTimeoutSeconds: 60, defaultMaxRetries: 1 },
      "/api/scheduler/policies": {
        job: { active: "fifo", available: ["fifo"] },
        cluster: { active: "best-fit", available: ["best-fit"] },
        local: { active: "least-loaded", available: ["least-loaded"] },
      },
      "/api/search": {
        jobs: [{ id: ids.job, label: job.name, kind: "job" }],
        clusters: [{ id: ids.cluster, label: cluster.name, kind: "cluster" }],
        workers: [{ id: ids.worker, label: worker.workerName, kind: "worker" }],
      },
      "/api/activity": [{
        eventId: "60000000-0000-0000-0000-000000000001",
        jobId: ids.job,
        eventType: "attempt.completed.v1",
        jobName: job.name,
        createdAt: "2026-07-13T12:00:03Z",
      }],
    };
    if (path in responses) await route.fulfill({ json: responses[path] });
    else await route.fulfill({ status: 404, json: { code: "not_found", message: "Not found" } });
  });
}

async function expectNoSeriousAxeViolations(page: Page) {
  await page.waitForTimeout(450);
  const { violations } = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  const serious = violations.filter(({ impact }) => impact === "serious" || impact === "critical");
  expect(serious, JSON.stringify(
    serious.map(({ id, help, nodes }) => ({ id, help, targets: nodes.map((node) => node.target) })),
    null,
    2,
  )).toEqual([]);
}

const publicRoutes = [
  { hash: "/", heading: "Personal distributed job scheduling, built for learning and experimentation." },
  { hash: "/signin", heading: "Sign in to your account" },
  { hash: "/register", heading: "Create your account" },
  { hash: "/missing", heading: "Page not found" },
] as const;

test("every major public route has no serious accessibility violations", async ({ page }) => {
  test.setTimeout(90_000);
  await mockPublicApi(page);
  for (const route of publicRoutes) {
    await page.goto(`/#${route.hash}`);
    await expect(page.getByRole("heading", { name: route.heading })).toBeVisible();
    await expectNoSeriousAxeViolations(page);
  }
});

const protectedRoutes = [
  { hash: "/jobs", heading: "Jobs" },
  { hash: `/jobs/${ids.job}`, heading: job.name },
  { hash: "/create", heading: "Create Job" },
  { hash: "/clusters", heading: "Clusters" },
  { hash: `/clusters/${ids.cluster}`, heading: cluster.name },
  { hash: "/workers", heading: "Workers" },
  { hash: `/workers/${ids.worker}`, heading: worker.workerName },
  { hash: "/history", heading: "History" },
  { hash: "/settings", heading: "Settings" },
] as const;

test("every major protected route has no serious accessibility violations", async ({ page }) => {
  test.setTimeout(120_000);
  await mockProtectedApi(page);
  for (const route of protectedRoutes) {
    await page.goto(`/#${route.hash}`);
    await expect(page.getByRole("heading", { name: route.heading, exact: true })).toBeVisible();
    await expectNoSeriousAxeViolations(page);
  }
});

test("search and activity dialogs trap focus, close with Escape, and restore their triggers", async ({ page }) => {
  await mockProtectedApi(page);
  await page.goto("/#/jobs");
  const searchTrigger = page.getByRole("button", { name: /Search jobs and topology/ });
  await searchTrigger.click();
  const searchDialog = page.getByRole("dialog", { name: "Global search" });
  const searchInput = searchDialog.getByRole("textbox", { name: "Search" });
  await expect(searchInput).toBeFocused();
  await searchInput.press("Shift+Tab");
  await expect(searchDialog.getByRole("button", { name: "Close" })).toBeFocused();
  await page.keyboard.press("Tab");
  await expect(searchInput).toBeFocused();
  await expectNoSeriousAxeViolations(page);
  await page.keyboard.press("Escape");
  await expect(searchDialog).toHaveCount(0);
  await expect(searchTrigger).toBeFocused();

  const activityTrigger = page.getByRole("button", { name: "Activity" });
  await activityTrigger.click();
  const activityDialog = page.getByRole("dialog", { name: "Recent activity" });
  const closeActivity = activityDialog.getByRole("button", { name: "Close activity" });
  await expect(closeActivity).toBeFocused();
  const activityItem = activityDialog.getByRole("button", { name: new RegExp(job.name) });
  await expect(activityItem).toBeVisible();
  await closeActivity.press("Shift+Tab");
  await expect(activityItem).toBeFocused();
  await page.keyboard.press("Tab");
  await expect(closeActivity).toBeFocused();
  await expectNoSeriousAxeViolations(page);
  await page.keyboard.press("Escape");
  await expect(activityDialog).toHaveCount(0);
  await expect(activityTrigger).toBeFocused();
});
