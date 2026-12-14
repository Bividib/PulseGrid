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
  command: "python -u -c \"import math,time; print(sum(math.sin(i) ** 2 + math.cos(i) ** 2 for i in range(200000))); time.sleep(60)\"",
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
  workerTotalCpu: 4,
  workerTotalMemoryMb: 4096,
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
        [`/api/clusters/${ids.cluster}/queue`]: {
          items: Array.from({ length: 6 }, (_, index) => ({
            id: `${String(index + 1).repeat(8)}-0000-0000-0000-00000000010${index}`,
            name: [
              "daily-sales-report",
              "customer-segmentation",
              "inventory-reconciliation",
              "ml-model-training",
              "data-warehouse-sync",
              "email-campaign-export",
            ][index],
            priority: [10, 5, 0, 10, 5, 0][index],
            queuedAt: new Date(
              Date.parse("2026-07-13T12:42:00Z") + index * 8 * 60_000,
            ).toISOString(),
            waitSeconds: 8_040 - index * 660,
            requestedCpu: [2, 4, 1, 8, 2, 1][index],
            requestedMemoryMb: [4096, 8192, 2048, 16384, 4096, 1024][index],
            jobType: "Waiting for placement",
          })),
          page: 0,
          size: 10,
          totalItems: 24,
          totalPages: 4,
          sort: "oldest",
        },
        [`/api/clusters/${ids.cluster}/performance`]: {
          from: "2026-07-13T11:00:00Z",
          to: "2026-07-13T12:00:00Z",
          selectedMetric: "average_wait_time",
          summary: {
            averageWaitSeconds: 6480,
            throughputJobsPerMinute: 18.4,
            averageExecutionSeconds: 1351,
            averageTimeToStartSeconds: 192,
            retryRatePercent: 8.2,
          },
          points: Array.from({ length: 24 }, (_, index) => ({
            at: new Date(
              Date.parse("2026-07-13T11:00:00Z") + index * 150_000,
            ).toISOString(),
            value:
              4500 +
              Math.sin(index / 3) * 900 +
              Math.max(0, index - 14) * 80,
          })),
          peak: 7920,
          latest: 5760,
          changePercent: -12.4,
        },
        [`/api/clusters/${ids.cluster}/configuration`]: {
          cluster: {
            clusterId: ids.cluster,
            name: cluster.name,
            region: cluster.region,
            description: "Primary local cluster for European workloads.",
            cpu: 6,
            memoryMb: 6144,
            vramMb: 8192,
            createdAt: "2026-07-13T10:00:00Z",
            updatedAt: "2026-07-13T12:00:00Z",
          },
          workers: [{
            workerId: ids.worker,
            name: worker.workerName,
            status: worker.status,
            stale: false,
            cpu: 2,
            memoryMb: 2048,
            vramMb: 2048,
            notes: "",
            routingEnabled: true,
            busy: false,
          }],
          capacity: {
            cpu: 6,
            memoryMb: 6144,
            vramMb: 8192,
            allocatedCpu: 2,
            allocatedMemoryMb: 2048,
            allocatedVramMb: 2048,
            remainingCpu: 4,
            remainingMemoryMb: 4096,
            remainingVramMb: 6144,
          },
          activity: [{
            activityId: "70000000-0000-0000-0000-000000000001",
            type: "WORKER_ADDED",
            description: "Worker worker-eu-a added",
            actor: user.displayName,
            createdAt: "2026-07-13T12:00:00Z",
          }],
        },
        [`/api/clusters/${ids.cluster}/configuration/activity`]: {
          items: [{
            activityId: "70000000-0000-0000-0000-000000000001",
            type: "WORKER_ADDED",
            description: "Worker worker-eu-a added",
            actor: user.displayName,
            createdAt: "2026-07-13T12:00:00Z",
          }],
          page: 0,
          size: 10,
          totalItems: 1,
          totalPages: 1,
          query: "",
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
        "/api/administration/broker-status": {
          health: "HEALTHY", connection: "CONNECTED", messageVpn: "pulsegrid", vpnState: "up",
          ingressRate: 8.4, egressRate: 8.1, queuedMessages: 3, deliveryIncidents: 0,
          connectedConsumers: 7, expectedConsumers: 7, uptimeSeconds: 310760,
          generatedAt: "2026-07-16T12:00:00Z", lastSuccessfulAt: "2026-07-16T12:00:00Z",
          stale: false, brokerManagerUrl: "http://localhost:8081",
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
  { hash: `/clusters/${ids.cluster}?tab=configuration`, heading: cluster.name },
  { hash: "/workers", heading: "Workers" },
  { hash: `/workers/${ids.worker}`, heading: worker.workerName },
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

test("dark appearance has no light-only surfaces across protected routes", async ({
  page,
}) => {
  test.setTimeout(120_000);
  await page.addInitScript(() =>
    localStorage.setItem("pulsegrid-theme", "dark"),
  );
  await mockProtectedApi(page);
  const routes = [
    "/jobs",
    `/jobs/${ids.job}`,
    `/jobs/${ids.job}?tab=attempts`,
    `/jobs/${ids.job}?tab=events`,
    "/create",
    "/clusters",
    `/clusters/${ids.cluster}`,
    `/clusters/${ids.cluster}?tab=workers`,
    `/clusters/${ids.cluster}?tab=queue`,
    `/clusters/${ids.cluster}?tab=metrics`,
    `/clusters/${ids.cluster}?tab=configuration`,
    "/workers",
    `/workers/${ids.worker}`,
    `/workers/${ids.worker}?tab=metrics`,
    `/workers/${ids.worker}?tab=configuration`,
    `/workers/${ids.worker}?tab=debug`,
    "/settings",
  ];

  for (const route of routes) {
    await page.goto(`/#${route}`);
    await expect(page.locator("main")).toBeVisible();
    await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
    const lightSurfaces = await page.locator("body").evaluate((body) =>
      [...body.querySelectorAll<HTMLElement>("*")]
        .filter((element) => {
          const rect = element.getBoundingClientRect();
          const style = getComputedStyle(element);
          if (
            rect.width < 24 ||
            rect.height < 20 ||
            style.display === "none" ||
            style.visibility === "hidden"
          ) {
            return false;
          }
          const color = style.backgroundColor.match(
            /rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?/,
          );
          if (!color || (color[4] !== undefined && Number(color[4]) === 0)) {
            return false;
          }
          return color.slice(1, 4).every((channel) => Number(channel) >= 240);
        })
        .map((element) => ({
          tag: element.tagName.toLowerCase(),
          className: element.className,
          text: element.textContent?.trim().replace(/\s+/g, " ").slice(0, 80),
          background: getComputedStyle(element).backgroundColor,
        })),
    );
    expect(lightSurfaces, `${route} contains light-only surfaces`).toEqual([]);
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
    { hash: `/clusters/${ids.cluster}?tab=queue`, name: "cluster-queue" },
    { hash: `/clusters/${ids.cluster}?tab=metrics`, name: "cluster-metrics" },
    { hash: `/clusters/${ids.cluster}?tab=configuration`, name: "cluster-configuration" },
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
      maxDiffPixels: 500,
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

test("job overview keeps commands bounded and exposes contextual navigation", async ({ page }) => {
  await mockProtectedApi(page);
  await page.goto(`/#/jobs/${ids.job}`);

  await expect(page.locator(".job-header-meta").getByText("Worker:", { exact: true })).toHaveCount(0);
  await expect(page.locator(".job-summary-panel dt").getByText("Tags", { exact: true })).toHaveCount(0);
  await expect(page.locator(".summary-command-value code")).toHaveCSS("white-space", "nowrap");

  await page.getByRole("button", { name: "View full command in Configuration" }).click();
  await expect(page).toHaveURL(new RegExp(`jobs/${ids.job}\\?tab=configuration$`));

  await page.goto(`/#/jobs/${ids.job}`);
  await page.getByRole("button", { name: "View all attempts" }).click();
  await expect(page).toHaveURL(new RegExp(`jobs/${ids.job}\\?tab=attempts$`));

  await page.goto(`/#/jobs/${ids.job}`);
  await page.locator(`.job-summary-panel a[href="#/workers/${ids.worker}"]`).click();
  await expect(page).toHaveURL(new RegExp(`workers/${ids.worker}$`));
});

test("execution Next opens review without submitting the job", async ({
  page,
}, testInfo) => {
  await mockProtectedApi(page);
  let submissions = 0;
  await page.route(
    (url) => url.pathname === "/api/jobs",
    async (route) => {
      if (route.request().method() !== "POST") {
        await route.fallback();
        return;
      }
      submissions += 1;
      await route.fulfill({ json: { jobId: ids.job } });
    },
  );

  await page.goto("/#/create");
  await page.getByLabel("Name").fill("Review first");
  await page.getByLabel("Container image").fill("python:3.12-slim");
  await page.getByLabel("Shell command").fill('python -c "print(42)"');
  await page.getByRole("button", { name: "Next" }).click();
  await expect(
    page.getByRole("heading", { name: "Resource requirements" }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Next" }).click();
  await expect(
    page.getByRole("heading", { name: "Execution", exact: true }),
  ).toBeVisible();
  if (!testInfo.project.name.includes("mobile")) {
    const panelBox = await page.locator(".execution-panel").boundingBox();
    const headingBox = await page
      .getByRole("heading", { name: "Execution", exact: true })
      .boundingBox();
    const nextBox = await page
      .getByRole("button", { name: "Next" })
      .boundingBox();
    expect(panelBox && headingBox && nextBox).toBeTruthy();
    const topPadding = headingBox!.y - panelBox!.y;
    const bottomPadding =
      panelBox!.y + panelBox!.height - (nextBox!.y + nextBox!.height);
    expect(Math.abs(topPadding - bottomPadding)).toBeLessThanOrEqual(3);
  }
  await page.getByRole("button", { name: "Next" }).click();

  await expect(
    page.getByRole("heading", { name: "Review and submit" }),
  ).toBeVisible();
  expect(submissions).toBe(0);
  await expect(page).toHaveURL("/#/create");

  await page.getByRole("button", { name: "Submit job" }).click();
  await expect.poll(() => submissions).toBe(1);
  await expect(page).toHaveURL(`/#/jobs/${ids.job}`);
});

test("running jobs show a neutral current state and refresh live log tails", async ({
  page,
}) => {
  await mockProtectedApi(page);
  const runningJob = {
    ...job,
    status: "RUNNING",
    finishedAt: null,
  };
  const runningAttempt = {
    attemptId: ids.attempt,
    jobId: ids.job,
    attemptNumber: 1,
    status: "RUNNING",
    clusterId: ids.cluster,
    clusterName: cluster.name,
    region: "eu",
    workerId: ids.worker,
    workerName: worker.workerName,
    startedAt: "2026-07-13T12:00:01Z",
    finishedAt: null,
    stdoutAvailable: true,
    stderrAvailable: true,
    artifactAvailable: true,
  };
  let logReads = 0;
  await page.route(
    (url) => url.pathname === `/api/jobs/${ids.job}`,
    (route) => route.fulfill({ json: runningJob }),
  );
  await page.route(
    (url) => url.pathname === `/api/jobs/${ids.job}/attempts`,
    (route) => route.fulfill({ json: [runningAttempt] }),
  );
  await page.route(
    (url) =>
      url.pathname ===
      `/api/jobs/${ids.job}/attempts/${ids.attempt}/logs/stdout`,
    (route) => {
      logReads += 1;
      return route.fulfill({
        json: {
          available: true,
          lines: logReads === 1 ? ["tick 1"] : ["tick 1", "tick 2"],
        },
      });
    },
  );

  await page.goto(`/#/jobs/${ids.job}?tab=events`);
  await expect(page.getByText("Current state")).toBeVisible();
  await expect(page.locator(".event-summary .danger")).toHaveCount(0);

  await page.goto(
    `/#/jobs/${ids.job}?tab=logs&attempt=1&stream=stdout`,
  );
  await expect(page.getByText("tick 1")).toBeVisible();
  await expect(page.getByText("tick 2")).toBeVisible({ timeout: 7_000 });
  expect(logReads).toBeGreaterThanOrEqual(2);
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

test("cluster queue, metrics, and configuration tabs are functional", async ({
  page,
}) => {
  await mockProtectedApi(page);
  await page.goto(`/#/clusters/${ids.cluster}?tab=queue`);
  await expect(page.getByRole("heading", { name: "Cluster queue" })).toBeAttached();
  await expect(page.getByText("daily-sales-report")).toBeVisible();
  await page.getByLabel("Priority").selectOption("high");
  await expect(page).toHaveURL(/tab=queue/);
  await page.getByRole("button", { name: "Metrics", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Performance over time" })).toBeVisible();
  await page.getByRole("button", { name: "24h" }).click();
  await expect(page.getByRole("button", { name: "24h" })).toHaveAttribute("aria-pressed", "true");
  await page.getByRole("button", { name: "Throughput", exact: true }).click();
  await expect(page.getByRole("button", { name: "Throughput", exact: true })).toHaveAttribute("aria-pressed", "true");
  await page.getByRole("button", { name: "Configuration", exact: true }).click();
  await expect(page.getByRole("heading", { name: "1 Basic Information" })).toBeVisible();
  await page.getByRole("button", { name: "Add Worker", exact: true }).evaluate((button: HTMLButtonElement) => button.click());
  await page.getByLabel("Worker Name").fill("worker-eu-b");
  await page.getByLabel("CPU (vCPU)").fill("2");
  await page.getByLabel("RAM (GB)", { exact: true }).fill("2");
  await page.getByLabel("VRAM (GB)", { exact: true }).fill("2");
  await expect(page.getByText("This worker can be provisioned.")).toBeVisible();
  const addWorkerDialog = page.getByRole("dialog", { name: "Add Worker" });
  await expect(addWorkerDialog.getByRole("switch", { name: "Start worker on submit" })).toHaveAttribute("aria-checked", "true");
  await expect(addWorkerDialog.getByRole("button", { name: "Add Worker", exact: true })).toBeEnabled();
  await addWorkerDialog.getByRole("button", { name: "Cancel" }).evaluate((button: HTMLButtonElement) => button.click());

  await page.getByRole("switch", { name: `Disable routing for ${worker.workerName}` }).evaluate((button: HTMLButtonElement) => button.click());
  const routingConfirmation = page.getByRole("alertdialog", { name: "Are you sure?" });
  await expect(routingConfirmation.getByText(`Disable routing for ${worker.workerName}?`, { exact: false })).toBeVisible();
  await routingConfirmation.getByRole("button", { name: "Cancel" }).evaluate((button: HTMLButtonElement) => button.click());

  await page.getByRole("button", { name: `Remove ${worker.workerName}` }).evaluate((button: HTMLButtonElement) => button.click());
  const removalConfirmation = page.getByRole("alertdialog", { name: "Are you sure?" });
  await expect(removalConfirmation.getByText(`Remove ${worker.workerName} from this cluster?`, { exact: false })).toBeVisible();
  await removalConfirmation.getByRole("button", { name: "Cancel" }).evaluate((button: HTMLButtonElement) => button.click());
});

test("cluster overview separates runtime use, worker allocation, and remaining capacity", async ({
  page,
}) => {
  await mockProtectedApi(page);
  const disabledWorker = {
    ...worker,
    workerId: "30000000-0000-0000-0000-000000000002",
    workerName: "worker-eu-b",
    status: "DRAINING",
  };
  await page.route(`**/api/clusters/${ids.cluster}/workers`, async (route) => {
    await route.fulfill({ json: [worker, disabledWorker] });
  });
  await page.route(`**/api/clusters/${ids.cluster}/configuration`, async (route) => {
    await route.fulfill({
      json: {
        cluster: {
          clusterId: ids.cluster,
          name: cluster.name,
          region: cluster.region,
          description: "Primary local cluster for European workloads.",
          cpu: 4,
          memoryMb: 4096,
          vramMb: 0,
          createdAt: "2026-07-13T10:00:00Z",
          updatedAt: "2026-07-13T12:00:00Z",
        },
        workers: [
          { workerId: worker.workerId, name: worker.workerName, status: worker.status, stale: false, cpu: 2, memoryMb: 2048, vramMb: 0, notes: "", routingEnabled: true, busy: false },
          { workerId: disabledWorker.workerId, name: disabledWorker.workerName, status: "DRAINING", stale: false, cpu: 2, memoryMb: 2048, vramMb: 0, notes: "", routingEnabled: false, busy: false },
        ],
        capacity: { cpu: 4, memoryMb: 4096, vramMb: 0, allocatedCpu: 4, allocatedMemoryMb: 4096, allocatedVramMb: 0, remainingCpu: 0, remainingMemoryMb: 0, remainingVramMb: 0 },
        activity: [],
      },
    });
  });
  await page.goto(`/#/clusters/${ids.cluster}`);
  const capacity = page.getByRole("heading", { name: "Cluster Capacity" }).locator("..");
  await expect(capacity.getByText("0 vCPU in use", { exact: true })).toBeVisible();
  await expect(capacity.getByText("2 vCPU from 1 worker", { exact: true })).toBeVisible();
  await expect(capacity.getByText("2 vCPU remaining", { exact: true })).toBeVisible();
  await expect(capacity.getByText("2 GiB from 1 worker", { exact: true })).toBeVisible();
  await expect(capacity.getByText("2 GiB remaining", { exact: true })).toBeVisible();
  await expect(capacity.getByText(/\(QDH\)/)).toHaveCount(0);
});

test("worker routing confirmation closes when the operation is rejected", async ({ page }) => {
  await mockProtectedApi(page);
  await page.route(
    `**/api/clusters/${ids.cluster}/workers/${ids.worker}/routing`,
    async (route) => route.fulfill({ status: 400, json: { message: "Worker cannot change routing." } }),
  );
  await page.goto(`/#/clusters/${ids.cluster}?tab=configuration`);
  await page.getByRole("switch", { name: `Disable routing for ${worker.workerName}` })
    .evaluate((button: HTMLButtonElement) => button.click());
  const dialog = page.getByRole("alertdialog", { name: "Are you sure?" });
  await dialog.getByRole("button", { name: "Disable routing" })
    .evaluate((button: HTMLButtonElement) => button.click());

  await expect(dialog).toHaveCount(0);
  await expect(page.getByText("The worker change could not be completed.")).toBeVisible();
});

test("detail-page back links preserve the actual navigation trail", async ({ page }) => {
  await mockProtectedApi(page);

  await page.goto("/#/clusters");
  await page.getByRole("link", { name: cluster.name, exact: true }).click();
  await page.getByRole("button", { name: "Workers", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/clusters/${ids.cluster}\\?tab=workers`));
  await page.getByRole("link", { name: worker.workerName, exact: true }).click();
  await expect(page.getByRole("link", { name: "Back to Cluster", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Back to Cluster", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/clusters/${ids.cluster}\\?tab=workers`));
  await expect(page.getByRole("link", { name: "Back to Clusters", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Back to Clusters", exact: true }).click();
  await expect(page).toHaveURL(/\/#\/clusters$/);

  await page.goto("/#/history");
  await expect(page).toHaveURL(/\/#\/jobs$/);
  await expect(page.getByRole("link", { name: "History", exact: true })).toHaveCount(0);

  await page.goto("/#/jobs");
  await page.getByRole("link", { name: job.name, exact: true }).click();
  await expect(page.getByRole("link", { name: "Back to Jobs", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Back to Jobs", exact: true }).click();
  await expect(page).toHaveURL(/\/#\/jobs$/);

  await page.route(`**/api/clusters/${ids.cluster}/queue**`, async (route) => {
    await route.fulfill({
      json: {
        items: [{ id: job.id, name: job.name, priority: job.priority, queuedAt: job.queuedAt, waitSeconds: 60, requestedCpu: 1, requestedMemoryMb: 512, jobType: "Waiting for placement" }],
        page: 0,
        size: 10,
        totalItems: 1,
        totalPages: 1,
        sort: "oldest",
      },
    });
  });
  await page.goto(`/#/clusters/${ids.cluster}?tab=queue`);
  await page.getByText(job.name, { exact: true }).click();
  await expect(page.getByRole("link", { name: "Back to Cluster", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Back to Cluster", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/clusters/${ids.cluster}\\?tab=queue`));
});

test("cluster view-all jobs reuses the filtered jobs page", async ({ page }) => {
  await mockProtectedApi(page);
  await page.goto(`/#/clusters/${ids.cluster}`);
  await expect(page.getByRole("button", { name: "Recent Jobs", exact: true })).toHaveCount(0);
  await page.getByRole("button", { name: "View all jobs", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/jobs\\?region=${cluster.region}`));
  await expect(page.getByLabel("Region", { exact: true })).toHaveValue(cluster.region);
  await expect(page.getByRole("link", { name: "Back to Cluster", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Back to Cluster", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/clusters/${ids.cluster}$`));

  await page.goto("/#/jobs");
  await expect(page.getByRole("link", { name: "Back to Cluster", exact: true })).toHaveCount(0);
});

test("worker view-all jobs exposes and applies the worker filter", async ({ page }) => {
  await mockProtectedApi(page);
  await page.goto(`/#/workers/${ids.worker}`);

  const filteredJobsRequest = page.waitForRequest((request) => {
    const url = new URL(request.url());
    return url.pathname === "/api/jobs" && url.searchParams.get("workerId") === ids.worker;
  });
  await page.getByRole("link", { name: /^View all jobs/ }).click();

  await filteredJobsRequest;
  await expect(page).toHaveURL(new RegExp(`/jobs\\?workerId=${ids.worker}`));
  await expect(page.getByLabel("Worker", { exact: true })).toHaveValue(worker.workerName);
  await expect(page.getByRole("link", { name: "Back to Worker", exact: true })).toBeVisible();

  await page.getByRole("button", { name: "Clear filters", exact: true }).click();
  await expect(page.getByLabel("Worker", { exact: true })).toHaveValue("");
  await expect(page).not.toHaveURL(/workerId=/);
});

test("job and worker searches submit on Enter or after a typing pause", async ({ page }) => {
  await mockProtectedApi(page);
  await page.route((url) => url.pathname === "/api/jobs", async (route) => {
    const url = new URL(route.request().url());
    const filtered = Boolean(url.searchParams.get("q") || url.searchParams.get("workerName"));
    await route.fulfill({
      json: {
        items: filtered ? [] : [job],
        page: 0,
        size: 25,
        totalItems: filtered ? 0 : 1,
        totalPages: filtered ? 0 : 1,
        sort: "createdAt,desc",
      },
    });
  });
  await page.goto("/#/jobs");

  await page.getByLabel("Search jobs", { exact: true }).fill("NO-SUCH-JOB");
  const enteredRequest = page.waitForRequest((request) => {
    const url = new URL(request.url());
    return url.pathname === "/api/jobs" && url.searchParams.get("q") === "NO-SUCH-JOB";
  });
  const enteredAt = Date.now();
  await page.getByLabel("Search jobs", { exact: true }).press("Enter");
  await enteredRequest;
  expect(Date.now() - enteredAt).toBeLessThan(450);
  await expect(page.getByText("No jobs match these filters.", { exact: true })).toBeVisible();
  await expect(page).toHaveURL(/q=NO-SUCH-JOB/);

  await page.getByRole("button", { name: "Clear filters", exact: true }).click();
  const debouncedRequest = page.waitForRequest((request) => {
    const url = new URL(request.url());
    return url.pathname === "/api/jobs" && url.searchParams.get("workerName") === "KAJHSCF";
  });
  await page.getByLabel("Worker", { exact: true }).fill("KAJHSCF");
  await debouncedRequest;
  await expect(page.getByText("No jobs match these filters.", { exact: true })).toBeVisible();
  await expect(page.getByLabel("Worker", { exact: true })).toBeFocused();
  await page.getByLabel("Worker", { exact: true }).pressSequentially("-MORE");
  await expect(page.getByLabel("Worker", { exact: true })).toHaveValue("KAJHSCF-MORE");
  await expect(page.getByLabel("Created", { exact: true })).toHaveCount(1);
  await expect(page.getByLabel("Created to", { exact: true })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Metrics", exact: true })).toHaveCount(0);
});

test("worker debug separates agent output from paginated job logs", async ({ page }) => {
  await mockProtectedApi(page);
  const activeWorker = {
    ...worker,
    status: "READY",
    activeAttempts: [{
      jobId: ids.job,
      attemptId: ids.attempt,
      attemptNumber: 1,
      executionId: "container-accessibility-1",
      image: "python:3.12-slim",
      requestedCpu: 1,
      requestedMemoryMb: 128,
      startedAt: "2026-07-13T12:00:01Z",
    }],
  };
  await page.route(`**/api/workers/${ids.worker}`, route => route.fulfill({ json: activeWorker }));
  await page.route(`**/api/workers/${ids.worker}/logs?*`, route => route.fulfill({
    json: {
      stdout: Array.from({ length: 45 }, (_, index) => `2026-07-13T12:00:${String(index).padStart(2, "0")}Z INFO 1 --- [worker] pulsegrid.Worker : agent line ${index + 1}`),
      stderr: [],
    },
  }));

  await page.goto(`/#/workers/${ids.worker}?tab=debug`);
  await expect(page.getByText("Recent heartbeat payload", { exact: true })).toHaveCount(0);
  await expect(page.getByText("Developer tools", { exact: true })).toHaveCount(0);
  await expect(page.getByText(/Container stdout and stderr are separate job logs/)).toBeVisible();
  await expect(page.getByText("Latest 45 bounded lines · page 1 of 3", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Older", exact: true }).click();
  await expect(page.getByText("Latest 45 bounded lines · page 2 of 3", { exact: true })).toBeVisible();
  await expect(page.getByRole("link", { name: /View job logs/ })).toHaveAttribute(
    "href",
    `#/jobs/${ids.job}?tab=logs&attempt=1`,
  );
});

test("failed lifecycle events use causal ordering and plain failure language", async ({ page }) => {
  await mockProtectedApi(page);
  const failedAt = "2026-07-13T12:00:03.000Z";
  const failedJob = { ...job, status: "DEAD_LETTER", retryCount: 1, maxRetries: 1, finishedAt: failedAt };
  const failedAttempt = {
    attemptId: ids.attempt,
    jobId: ids.job,
    attemptNumber: 1,
    status: "FAILED",
    clusterId: ids.cluster,
    clusterName: cluster.name,
    region: "eu",
    workerId: ids.worker,
    workerName: worker.workerName,
    exitCode: 2,
    startedAt: "2026-07-13T12:00:01Z",
    finishedAt: failedAt,
    stdoutAvailable: true,
    stderrAvailable: true,
    artifactAvailable: false,
  };
  const sameTimestampEvents = [
    { eventId: "60000000-0000-0000-0000-000000000012", jobId: ids.job, attemptId: ids.attempt, eventType: "job.retrying", payload: { retryCount: 1 }, createdAt: failedAt },
    { eventId: "60000000-0000-0000-0000-000000000011", jobId: ids.job, attemptId: ids.attempt, eventType: "attempt.failed", payload: { exitCode: 2 }, createdAt: failedAt },
    { eventId: "60000000-0000-0000-0000-000000000013", jobId: ids.job, attemptId: ids.attempt, eventType: "job.dead_lettered", payload: { retryCount: 1, maxRetries: 1 }, createdAt: failedAt },
  ];
  await page.route(url => url.pathname === `/api/jobs/${ids.job}`, route => route.fulfill({ json: failedJob }));
  await page.route(url => url.pathname === `/api/jobs/${ids.job}/attempts`, route => route.fulfill({ json: [failedAttempt] }));
  await page.route(url => url.pathname === `/api/jobs/${ids.job}/events`, route => route.fulfill({ json: sameTimestampEvents }));

  await page.goto(`/#/jobs/${ids.job}?tab=events`);
  await expect(page.locator(".event-row summary > b")).toHaveText([
    "Attempt failed",
    "Job retrying",
    "Job failed",
  ]);
  await expect(page.getByText(/dead[ -]?letter/i)).toHaveCount(0);
  await expect(page.getByText("Failed", { exact: true }).first()).toBeVisible();
});

test("cluster list availability uses live worker capacity instead of the cluster ceiling", async ({ page }) => {
  await mockProtectedApi(page);
  await page.route("**/api/clusters", async (route) => {
    await route.fulfill({
      json: [
        cluster,
        {
          ...cluster,
          clusterId: "10000000-0000-0000-0000-000000000002",
          name: "Busy worker pool",
          availableCpu: 2,
          availableMemoryMb: 2048,
          runningAttemptCount: 1,
        },
      ],
    });
  });
  await page.goto("/#/clusters");
  await expect(page.getByText("100% available", { exact: true })).toHaveCount(2);
  await expect(page.getByText("50% available", { exact: true })).toHaveCount(2);
  await expect(page.getByText("4 vCPU", { exact: true })).toBeVisible();
  await expect(page.getByText("4 GiB", { exact: true })).toBeVisible();
});

test("sign out uses an explicit logout icon", async ({ page }) => {
  await mockProtectedApi(page);
  await page.goto("/#/jobs");
  await expect(
    page.getByRole("button", { name: "Sign out" }).locator(".lucide-log-out"),
  ).toBeVisible();
});

test("lifecycle events preserve chronology across job and attempt events", async ({
  page,
}) => {
  await mockProtectedApi(page);
  const cancelledAttempt = {
    attemptId: ids.attempt,
    jobId: ids.job,
    attemptNumber: 1,
    status: "CANCELLED",
    clusterId: ids.cluster,
    clusterName: cluster.name,
    region: "eu",
    workerId: ids.worker,
    workerName: worker.workerName,
    exitCode: null,
    startedAt: "2026-07-13T12:00:02Z",
    finishedAt: "2026-07-13T12:00:05Z",
    stdoutAvailable: true,
    stderrAvailable: true,
    artifactAvailable: false,
  };
  const cancelledEvents = [
    {
      eventId: "61000000-0000-0000-0000-000000000001",
      jobId: ids.job,
      attemptId: null,
      eventType: "job.queued",
      payload: {},
      createdAt: "2026-07-13T12:00:00Z",
    },
    {
      eventId: "61000000-0000-0000-0000-000000000002",
      jobId: ids.job,
      attemptId: ids.attempt,
      eventType: "job.routed",
      payload: { region: "eu", attemptNumber: 1 },
      createdAt: "2026-07-13T12:00:01Z",
    },
    {
      eventId: "61000000-0000-0000-0000-000000000003",
      jobId: ids.job,
      attemptId: ids.attempt,
      eventType: "job.cancel_requested",
      payload: {},
      createdAt: "2026-07-13T12:00:04Z",
    },
    {
      eventId: "61000000-0000-0000-0000-000000000004",
      jobId: ids.job,
      attemptId: ids.attempt,
      eventType: "attempt.cancelled",
      payload: {},
      createdAt: "2026-07-13T12:00:05Z",
    },
    {
      eventId: "61000000-0000-0000-0000-000000000005",
      jobId: ids.job,
      attemptId: null,
      eventType: "job.cancelled",
      payload: {},
      createdAt: "2026-07-13T12:00:06Z",
    },
  ];
  await page.route(
    (url) => url.pathname === `/api/jobs/${ids.job}`,
    (route) => route.fulfill({ json: { ...job, status: "CANCELLED" } }),
  );
  await page.route(
    (url) => url.pathname === `/api/jobs/${ids.job}/attempts`,
    (route) => route.fulfill({ json: [cancelledAttempt] }),
  );
  await page.route(
    (url) => url.pathname === `/api/jobs/${ids.job}/events`,
    (route) => route.fulfill({ json: cancelledEvents }),
  );

  await page.goto(`/#/jobs/${ids.job}?tab=events`);
  await expect(page.locator(".attempt-events summary b")).toHaveText([
    "Job queued",
    "Job routed",
    "Cancellation requested",
    "Attempt cancelled",
    "Job cancelled",
  ]);
});

test("search and notification dialogs stay aligned, support deletion, and restore focus", async ({
  page,
}) => {
  await mockProtectedApi(page);
  const notificationOne = {
    id: "70000000-0000-0000-0000-000000000001",
    jobId: ids.job,
    category: "SUCCEEDED",
    title: "Accessible research run succeeded",
    message: "The workload completed successfully.",
    readAt: null,
    createdAt: "2026-07-13T12:00:03Z",
  };
  const notificationTwo = {
    ...notificationOne,
    id: "70000000-0000-0000-0000-000000000002",
    title: "Second run succeeded",
    readAt: "2026-07-13T12:01:00Z",
  };
  let notificationItems = [notificationOne, notificationTwo];
  let deletedOne = 0;
  let deletedAll = 0;
  await page.route(
    (url) => url.pathname.startsWith("/api/notifications"),
    async (route) => {
      const path = new URL(route.request().url()).pathname;
      if (route.request().method() === "DELETE") {
        if (path === "/api/notifications") {
          deletedAll += 1;
          notificationItems = [];
          await route.fulfill({ json: { deleted: 1 } });
        } else {
          deletedOne += 1;
          notificationItems = notificationItems.filter(
            (item) => !path.endsWith(item.id),
          );
          await route.fulfill({ status: 204 });
        }
        return;
      }
      await route.fulfill({
        json: {
          items: notificationItems,
          page: 0,
          size: 20,
          totalItems: notificationItems.length,
          totalPages: notificationItems.length ? 1 : 0,
          unreadCount: notificationItems.filter((item) => !item.readAt).length,
        },
      });
    },
  );
  await page.goto("/#/jobs");
  await expect(page.getByText("System healthy")).toHaveCount(0);
  await expect(page.getByText(/WebSocket connected/)).toHaveCount(0);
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

  const notificationTrigger = page.getByRole("button", {
    name: /Notifications/,
  });
  await notificationTrigger.click();
  const notificationDialog = page.getByRole("dialog", {
    name: "Notifications",
  });
  await expect(notificationDialog).toBeVisible();
  expect(
    await notificationDialog.evaluate((panel) => {
      const rect = panel.getBoundingClientRect();
      return (
        rect.left >= 0 &&
        rect.right <= document.documentElement.clientWidth &&
        rect.top >= 0 &&
        rect.bottom <= document.documentElement.clientHeight
      );
    }),
  ).toBe(true);
  await expect(
    notificationDialog.getByRole("button", { name: "Mark all read" }),
  ).toBeFocused();
  await expectNoSeriousAxeViolations(page);
  await notificationDialog
    .getByRole("button", {
      name: `Delete notification: ${notificationOne.title}`,
    })
    .click();
  await expect
    .poll(() => deletedOne)
    .toBe(1);
  await expect(notificationDialog.getByText(notificationOne.title)).toHaveCount(
    0,
  );
  page.once("dialog", (dialog) => dialog.accept());
  await notificationDialog
    .getByRole("button", { name: "Delete all" })
    .click();
  await expect
    .poll(() => deletedAll)
    .toBe(1);
  await expect(notificationDialog.getByText("No notifications.")).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(notificationDialog).toHaveCount(0);
  await expect(notificationTrigger).toBeFocused();
});
