import { expect, test } from "@playwright/test";

const jobs = [
  {
    id: "job-demo-1",
    name: "Monte Carlo sweep",
    image: "python:3.11",
    command: "python monte_carlo.py",
    status: "RUNNING",
    queued_at: "2026-06-18T12:00:00Z"
  },
  {
    id: "job-demo-2",
    name: "Backtest window 50",
    image: "python:3.11",
    command: "python backtest.py --window 50",
    status: "QUEUED",
    queued_at: "2026-06-18T12:01:00Z"
  }
];

const clusters = [
  {
    clusterId: "cluster-eu",
    name: "Europe Local Cluster",
    region: "eu",
    status: "HEALTHY",
    totalCpu: 6,
    totalMemoryMb: 6144,
    lastCapacityReportAt: "2026-06-18T12:00:00Z"
  }
];

const workers = [
  {
    workerId: "worker-eu-a",
    clusterId: "cluster-eu",
    workerName: "worker-eu-a",
    region: "eu",
    heartbeatSequence: 4,
    status: "HEALTHY",
    stale: false,
    totalCpu: 2,
    totalMemoryMb: 2048,
    availableCpu: 1,
    availableMemoryMb: 1024,
    tags: {},
    receivedAt: "2026-06-18T12:00:05Z"
  }
];

test.beforeEach(async ({ page }) => {
  await page.routeWebSocket("**/ws", (socket) => socket.close());
  await page.route("**/api/jobs/*/attempts/*/logs/*", (route) => route.fulfill({
    contentType: "application/json",
    json: { available: false, lines: [] }
  }));
  await page.route("**/api/jobs/*/attempts", (route) => route.fulfill({ contentType: "application/json", json: [] }));
  await page.route("**/api/jobs/*/events", (route) => route.fulfill({ contentType: "application/json", json: [] }));
  await page.route("**/api/jobs/*", (route) => route.fulfill({
    contentType: "application/json",
    json: {
      id: "job-demo",
      name: "Priority research run",
      image: "python:3.11",
      command: "python monte_carlo.py",
      preferredRegion: "eu",
      regionMode: "PREFER",
      requestedCpu: 1,
      requestedMemoryMb: 256,
      priority: 0,
      timeoutSeconds: 60,
      maxRetries: 1,
      retryCount: 0,
      status: "QUEUED",
      queuedAt: "2026-06-18T12:00:00Z"
    }
  }));
  await page.route("**/api/clusters", (route) => route.fulfill({ contentType: "application/json", json: clusters }));
  await page.route("**/api/workers", (route) => route.fulfill({ contentType: "application/json", json: workers }));
  await page.route("**/api/jobs", async (route) => {
    if (route.request().method() === "GET") {
      await route.fulfill({ contentType: "application/json", json: jobs });
      return;
    }
    await route.fulfill({
      contentType: "application/json",
      json: { submissionId: "submission-demo", jobId: "job-demo", status: "QUEUED" },
      status: 202
    });
  });
});

test("renders the jobs dashboard and captures the reference view", async ({ page }, testInfo) => {
  await page.goto("/#/jobs");
  await expect(page.getByRole("heading", { name: "Jobs", exact: true })).toBeVisible();
  await expect(page.getByText(/Monte Carlo sweep|Example sleep job/).first()).toBeVisible();
  await expect(page.getByRole("button", { name: "New Job" })).toBeVisible();

  const hasHorizontalOverflow = await page.evaluate(
    () => document.documentElement.scrollWidth > document.documentElement.clientWidth
  );
  expect(hasHorizontalOverflow).toBe(false);

  await testInfo.attach(`jobs-${testInfo.project.name}`, {
    body: await page.screenshot({ fullPage: true }),
    contentType: "image/png"
  });
});

test("navigates through the operational views", async ({ page }) => {
  await page.goto("/#/jobs");

  if (test.info().project.name.includes("mobile")) {
    await page.getByRole("button", { name: "Open navigation" }).click();
  }
  await page.getByRole("button", { name: "Clusters" }).click();
  await expect(page.getByRole("heading", { name: "Clusters", exact: true })).toBeVisible();

  if (test.info().project.name.includes("mobile")) {
    await page.getByRole("button", { name: "Open navigation" }).click();
  }
  await page.getByRole("button", { name: "Workers" }).click();
  await expect(page.getByRole("heading", { name: "Workers", exact: true })).toBeVisible();

  if (test.info().project.name.includes("mobile")) {
    await page.getByRole("button", { name: "Open navigation" }).click();
  }
  await page.getByRole("button", { name: "Settings" }).click();
  await expect(page.getByRole("heading", { name: "Settings", exact: true })).toBeVisible();
});

test("submits a job from the create workflow", async ({ page }) => {
  await page.goto("/#/create");
  await expect(page.getByRole("heading", { name: "Create Job", exact: true })).toBeVisible();

  await page.getByRole("button", { name: /Basics/ }).click();
  await page.getByLabel("Name").fill("Priority research run");

  await page.getByRole("button", { name: /Review/ }).click();
  const submission = page.waitForRequest(
    (request) => request.url().includes("/api/jobs") && request.method() === "POST"
  );
  await page.getByRole("button", { name: /Submit Job/ }).click();

  const request = await submission;
  expect(request.postDataJSON()).toMatchObject({
    name: "Priority research run",
    preferredRegion: "eu",
    regionMode: "PREFER",
  });
});
