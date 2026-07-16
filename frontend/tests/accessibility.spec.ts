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
  await page.route(
    (url) => url.pathname.startsWith("/api/"),
    async (route) => {
      const path = new URL(route.request().url()).pathname;
      if (path === "/api/auth/me") {
        await route.fulfill({
          status: 401,
          json: { code: "auth.required", message: "Required" },
        });
      } else if (path === "/api/auth/options") {
        await route.fulfill({
          json: {
            password: true,
            registration: true,
            google: false,
            github: false,
          },
        });
      } else {
        await route.fulfill({
          status: 404,
          json: { code: "not_found", message: "Not found" },
        });
      }
    },
  );
}

async function mockProtectedApi(page: Page) {
  await page.routeWebSocket("**/ws", (socket) => socket.close());
  await page.route(
    (url) => url.pathname.startsWith("/api/"),
    async (route) => {
      const path = new URL(route.request().url()).pathname;
      const responses: Record<string, unknown> = {
        "/api/auth/me": user,
        "/api/auth/options": {
          password: true,
          registration: true,
          google: false,
          github: false,
        },
        "/api/auth/csrf": {
          headerName: "X-CSRF-TOKEN",
          token: "accessibility-token",
        },
        "/api/jobs": {
          items: [job],
          page: 0,
          size: 25,
          totalItems: 1,
          totalPages: 1,
          sort: "createdAt,desc",
        },
        [`/api/jobs/${ids.job}`]: job,
        [`/api/jobs/${ids.job}/attempts`]: [
          {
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
            startedAt: "2026-07-13T12:00:01Z",
            finishedAt: "2026-07-13T12:00:03Z",
            stdoutAvailable: true,
            stderrAvailable: true,
            artifactAvailable: true,
          },
        ],
        [`/api/jobs/${ids.job}/events`]: [
          {
            eventId: "60000000-0000-0000-0000-000000000001",
            jobId: ids.job,
            attemptId: ids.attempt,
            eventType: "job.routed",
            payload: { region: "eu", attemptNumber: 1 },
            createdAt: "2026-07-13T12:00:00Z",
          },
          {
            eventId: "60000000-0000-0000-0000-000000000002",
            jobId: ids.job,
            attemptId: ids.attempt,
            eventType: "attempt.assigned",
            payload: { workerName: "worker-eu-a" },
            createdAt: "2026-07-13T12:00:01Z",
          },
          {
            eventId: "60000000-0000-0000-0000-000000000003",
            jobId: ids.job,
            attemptId: ids.attempt,
            eventType: "attempt.started",
            payload: { workerName: "worker-eu-a" },
            createdAt: "2026-07-13T12:00:01Z",
          },
          {
            eventId: "60000000-0000-0000-0000-000000000004",
            jobId: ids.job,
            attemptId: ids.attempt,
            eventType: "attempt.completed",
            payload: { status: "SUCCEEDED", exitCode: 0 },
            createdAt: "2026-07-13T12:00:03Z",
          },
        ],
        [`/api/jobs/${ids.job}/attempts/${ids.attempt}/logs/stdout`]: {
          available: true,
          lines: ["complete"],
        },
        [`/api/jobs/${ids.job}/attempts/${ids.attempt}/logs/stderr`]: {
          available: true,
          lines: [],
        },
        "/api/clusters": [cluster],
        [`/api/clusters/${ids.cluster}`]: cluster,
        [`/api/clusters/${ids.cluster}/workers`]: [worker],
        [`/api/clusters/${ids.cluster}/jobs`]: {
          items: [job],
          page: 0,
          size: 10,
          totalItems: 1,
          totalPages: 1,
          sort: "createdAt,desc",
        },
        "/api/workers": [worker],
        [`/api/workers/${ids.worker}`]: worker,
        "/api/settings": {
          defaultPreferredRegion: null,
          defaultRegionMode: "ANY",
          defaultTimeoutSeconds: 60,
          defaultMaxRetries: 1,
        },
        "/api/dashboard/summary": {
          totalJobs: 1,
          activeJobs: 0,
          queuedJobs: 0,
          terminalJobs: 1,
          healthyClusters: 1,
          totalClusters: 1,
          healthyWorkers: 1,
          totalWorkers: 1,
          generatedAt: "2026-07-16T12:00:00Z",
        },
        "/api/notifications": {
          items: [],
          page: 0,
          size: 20,
          totalItems: 0,
          totalPages: 0,
          unreadCount: 0,
        },
        "/api/notification-preferences": {
          succeeded: true,
          failed: true,
          retrying: true,
          cancelled: true,
          administrativeOperations: true,
        },
        "/api/jobs/tag-suggestions": {
          keys: ["project"],
          values: { project: ["accessibility"] },
        },
        "/api/scheduler/policies": {
          job: { active: "fifo", available: ["fifo"] },
          cluster: { active: "best-fit", available: ["best-fit"] },
          local: { active: "least-loaded", available: ["least-loaded"] },
        },
        "/api/search": {
          jobs: [{ id: ids.job, label: job.name, kind: "job" }],
          clusters: [{ id: ids.cluster, label: cluster.name, kind: "cluster" }],
          workers: [
            { id: ids.worker, label: worker.workerName, kind: "worker" },
          ],
        },
        "/api/activity": [
          {
            eventId: "60000000-0000-0000-0000-000000000001",
            jobId: ids.job,
            eventType: "attempt.completed.v1",
            jobName: job.name,
            createdAt: "2026-07-13T12:00:03Z",
          },
        ],
      };
      if (path in responses) await route.fulfill({ json: responses[path] });
      else
        await route.fulfill({
          status: 404,
          json: { code: "not_found", message: "Not found" },
        });
    },
  );
}

async function expectNoSeriousAxeViolations(page: Page) {
  await page.waitForTimeout(450);
  const { violations } = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  const serious = violations.filter(
    ({ impact }) => impact === "serious" || impact === "critical",
  );
  expect(
    serious,
    JSON.stringify(
      serious.map(({ id, help, nodes }) => ({
        id,
        help,
        targets: nodes.map((node) => node.target),
      })),
      null,
      2,
    ),
  ).toEqual([]);
}

const publicRoutes = [
  {
    hash: "/",
    heading:
      "Personal distributed job scheduling, built for learning and experimentation.",
  },
  { hash: "/signin", heading: "Sign in to your account" },
  { hash: "/register", heading: "Create your account" },
  { hash: "/missing", heading: "Page not found" },
] as const;

test("every major public route has no serious accessibility violations", async ({
  page,
}) => {
  test.setTimeout(90_000);
  await mockPublicApi(page);
  for (const route of publicRoutes) {
    await page.goto(`/#${route.hash}`);
    await expect(
      page.getByRole("heading", { name: route.heading }),
    ).toBeVisible();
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

test("every major protected route has no serious accessibility violations", async ({
  page,
}) => {
  test.setTimeout(120_000);
  await mockProtectedApi(page);
  for (const route of protectedRoutes) {
    await page.goto(`/#${route.hash}`);
    await expect(
      page.getByRole("heading", { name: route.heading, exact: true }),
    ).toBeVisible();
    await expectNoSeriousAxeViolations(page);
  }
});

test("reference and supporting routes have stable visual baselines", async ({
  page,
}, testInfo) => {
  test.setTimeout(120_000);
  const mobile = testInfo.project.name.includes("mobile");
  await page.setViewportSize(
    mobile ? { width: 390, height: 844 } : { width: 1700, height: 956 },
  );
  await page.addInitScript(() =>
    localStorage.setItem("pulsegrid-theme", "light"),
  );
  await mockProtectedApi(page);
  const routes = [
    { hash: "/jobs", name: "jobs" },
    { hash: `/jobs/${ids.job}`, name: "job-detail" },
    { hash: `/jobs/${ids.job}?tab=attempts`, name: "job-attempts" },
    { hash: `/jobs/${ids.job}?tab=events`, name: "job-events" },
    { hash: "/create", name: "create-job" },
    { hash: "/clusters", name: "clusters" },
    { hash: `/clusters/${ids.cluster}`, name: "cluster-detail" },
    { hash: "/workers", name: "workers" },
    { hash: "/settings", name: "settings" },
  ];
  for (const route of routes) {
    await page.goto(`/#${route.hash}`);
    await expect(page.locator("main")).toBeVisible();
    if (route.name === "jobs") {
      const actions = page.getByRole("button", {
        name: `Actions for ${job.name}`,
      });
      await actions.click();
      await expect(
        page.getByRole("menuitem", { name: "View", exact: true }),
      ).toBeVisible();
      await expect(page).toHaveScreenshot("jobs-actions-menu.png", {
        animations: "disabled",
        caret: "hide",
        fullPage: true,
        maxDiffPixels: 250,
      });
      await actions.click();
    }
    if (route.name === "create-job") {
      await expect(page).toHaveScreenshot("create-job-basics.png", {
        animations: "disabled",
        caret: "hide",
        fullPage: true,
      });
      await page.getByLabel("Name").fill("Reference job");
      await page.getByLabel("Container image").fill("python:3.12-slim");
      await page.getByLabel("Shell command").fill("python worker.py");
      await page.getByRole("button", { name: "Next" }).click();
      await expect(
        page.getByRole("heading", { name: "Resource requirements" }),
      ).toBeVisible();
      await expect(page).toHaveScreenshot("create-job.png", {
        animations: "disabled",
        caret: "hide",
        fullPage: true,
      });
      await page.getByRole("button", { name: /Execution/ }).click();
      await expect(
        page.getByRole("heading", { name: "Execution", exact: true }),
      ).toBeVisible();
      await expect(page).toHaveScreenshot("create-job-execution.png", {
        animations: "disabled",
        caret: "hide",
        fullPage: true,
      });
      continue;
    }
    if (route.name === "job-events") {
      const completedEvent = page
        .locator("details.event-row")
        .filter({ hasText: "Attempt completed" });
      await completedEvent.locator("summary").click();
      await expect(completedEvent).toHaveAttribute("open", "");
      await expect(page).toHaveScreenshot("job-events-expanded.png", {
        animations: "disabled",
        caret: "hide",
        fullPage: true,
      });
      await completedEvent.locator("summary").click();
    }
    await expect(page).toHaveScreenshot(`${route.name}.png`, {
      animations: "disabled",
      caret: "hide",
      fullPage: true,
    });
  }
});

test("job overview previews the first 50 stderr lines when stdout is empty", async ({
  page,
}) => {
  await mockProtectedApi(page);
  const stdoutPath = `/api/jobs/${ids.job}/attempts/${ids.attempt}/logs/stdout`;
  const stderrPath = `/api/jobs/${ids.job}/attempts/${ids.attempt}/logs/stderr`;
  await page.route(
    (url) => url.pathname === stdoutPath,
    (route) => route.fulfill({ json: { available: true, lines: [] } }),
  );
  await page.route(
    (url) => url.pathname === stderrPath,
    (route) =>
      route.fulfill({
        json: {
          available: true,
          lines: Array.from(
            { length: 60 },
            (_, index) => `stderr line ${index + 1}`,
          ),
        },
      }),
  );

  await page.goto(`/#/jobs/${ids.job}`);
  await expect(
    page.getByRole("heading", { name: "Log preview" }),
  ).toBeVisible();
  await expect(
    page.getByText("Showing first 50 lines from stderr"),
  ).toBeVisible();
  const preview = page.locator(".log-preview-panel pre");
  await expect(preview).toBeVisible();
  expect((await preview.innerText()).split("\n")).toHaveLength(50);
  await page.getByRole("button", { name: "View full logs" }).click();
  await expect(page).toHaveURL(/tab=logs.*stream=stderr/);
});

test("worker listings use clickable rows without redundant ellipsis actions", async ({
  page,
}) => {
  await mockProtectedApi(page);
  await page.goto("/#/workers");
  const workerRow = page.getByRole("row", { name: /worker-eu-a/ });
  await expect(workerRow).toHaveClass(/clickable-row/);
  await expect(page.getByLabel(`View ${worker.workerName}`)).toHaveCount(0);
  await workerRow.click();
  await expect(page).toHaveURL(`/#/workers/${ids.worker}`);
});

test("search and activity dialogs trap focus, close with Escape, and restore their triggers", async ({
  page,
}) => {
  await mockProtectedApi(page);
  await page.goto("/#/jobs");
  const searchTrigger = page.getByRole("button", {
    name: /Search jobs and topology/,
  });
  await searchTrigger.click();
  const searchDialog = page.getByRole("dialog", { name: "Global search" });
  const searchInput = searchDialog.getByRole("textbox", { name: "Search" });
  await expect(searchInput).toBeFocused();
  await searchInput.press("Shift+Tab");
  await expect(
    searchDialog.getByRole("button", { name: "Close" }),
  ).toBeFocused();
  await page.keyboard.press("Tab");
  await expect(searchInput).toBeFocused();
  await expectNoSeriousAxeViolations(page);
  await page.keyboard.press("Escape");
  await expect(searchDialog).toHaveCount(0);
  await expect(searchTrigger).toBeFocused();

  const activityTrigger = page.getByRole("button", { name: "Activity" });
  await activityTrigger.click();
  const activityDialog = page.getByRole("dialog", { name: "Recent activity" });
  const closeActivity = activityDialog.getByRole("button", {
    name: "Close activity",
  });
  await expect(closeActivity).toBeFocused();
  const activityItem = activityDialog.getByRole("button", {
    name: new RegExp(job.name),
  });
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
