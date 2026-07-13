import {
  expect,
  test,
  type APIRequestContext,
  type Page,
} from "@playwright/test";

type JobSummary = { id: string; name: string; status: string };
type JobPage = { items: JobSummary[] };
type Attempt = { attemptId: string; status: string; workerName?: string };

const terminalStatuses = new Set([
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
  "TIMED_OUT",
  "DEAD_LETTER",
]);

function identity(runId: string, suffix: "a" | "b") {
  return {
    displayName: `PulseGrid live ${suffix.toUpperCase()} ${runId}`,
    email: `pulsegrid-live-${runId}-${suffix}@example.test`,
    // This is a local disposable test credential, not an application secret.
    password: "PulseGrid!Live42",
  };
}

async function register(page: Page, user: ReturnType<typeof identity>) {
  await page.goto("/#/register");
  await page.getByLabel("Display name").fill(user.displayName);
  await page.getByLabel("Email address").fill(user.email);
  await page.getByLabel("Password", { exact: true }).fill(user.password);
  await page.getByLabel("Confirm password").fill(user.password);
  await page.getByRole("button", { name: "Create account", exact: true }).click();
  await expect(page).toHaveURL(/#\/jobs$/);
  await expect(page.getByRole("heading", { name: "Jobs" })).toBeVisible();
}

async function csrf(request: APIRequestContext) {
  const response = await request.get("/api/auth/csrf");
  expect(response.ok()).toBe(true);
  return (await response.json()) as { headerName: string; token: string };
}

async function postWithCsrf(
  request: APIRequestContext,
  path: string,
  data?: unknown,
) {
  const token = await csrf(request);
  return request.post(path, {
    data,
    headers: { [token.headerName]: token.token },
  });
}

async function job(request: APIRequestContext, jobId: string) {
  const response = await request.get(`/api/jobs/${jobId}`);
  expect(response.status()).toBe(200);
  return (await response.json()) as JobSummary;
}

async function cancelNonterminalRunJobs(
  request: APIRequestContext,
  runId: string,
) {
  const response = await request.get(
    `/api/jobs?q=${encodeURIComponent(runId)}&size=100`,
  );
  if (!response.ok()) return;
  const jobs = ((await response.json()) as JobPage).items;
  for (const ownedJob of jobs) {
    if (!terminalStatuses.has(ownedJob.status)) {
      await postWithCsrf(request, `/api/jobs/${ownedJob.id}/cancel`, {
        reason: `Live E2E cleanup ${runId}`,
      });
    }
  }
}

async function logout(request: APIRequestContext) {
  const response = await postWithCsrf(request, "/api/auth/logout");
  expect([204, 401]).toContain(response.status());
}

test("live PostgreSQL lifecycle and two-user ownership isolation", async ({
  browser,
}) => {
  const runId = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  const marker = `pulsegrid-live-ok-${runId}`;
  const jobName = `live-lifecycle-${runId}`;
  const userA = identity(runId, "a");
  const userB = identity(runId, "b");
  const contextA = await browser.newContext();
  const contextB = await browser.newContext();
  let jobId: string | undefined;

  try {
    const pageA = await contextA.newPage();
    await register(pageA, userA);

    await pageA.getByRole("link", { name: "New Job" }).click();
    await expect(pageA.getByRole("heading", { name: "Create Job" })).toBeVisible();
    await pageA.getByLabel("Name", { exact: true }).fill(jobName);
    await pageA.getByLabel("Image", { exact: true }).fill("alpine:3.20");
    await pageA.getByLabel("Command", { exact: true }).fill(`echo ${marker}`);
    await pageA.getByLabel(/Tags/).fill(`e2eRun=${runId}`);
    await pageA.getByRole("button", { name: "Submit job" }).click();
    await expect(pageA).toHaveURL(/#\/jobs\/[0-9a-f-]+$/);
    jobId = pageA.url().match(/#\/jobs\/([0-9a-f-]+)$/)?.[1];
    expect(jobId, "submission must navigate to its durable job ID").toBeTruthy();

    await expect
      .poll(async () => (await job(contextA.request, jobId!)).status, {
        message: "the safe Alpine workload should reach SUCCEEDED through the live workers",
        timeout: 180_000,
        intervals: [500, 1_000, 2_000, 5_000],
      })
      .toBe("SUCCEEDED");

    const attemptsResponse = await contextA.request.get(
      `/api/jobs/${jobId}/attempts`,
    );
    expect(attemptsResponse.status()).toBe(200);
    const attempts = (await attemptsResponse.json()) as Attempt[];
    expect(attempts).toHaveLength(1);
    expect(attempts[0]).toMatchObject({ status: "SUCCEEDED" });
    expect(attempts[0].workerName).toBeTruthy();

    const logsResponse = await contextA.request.get(
      `/api/jobs/${jobId}/attempts/${attempts[0].attemptId}/logs/stdout?maxLines=20`,
    );
    expect(logsResponse.status()).toBe(200);
    expect(JSON.stringify(await logsResponse.json())).toContain(marker);

    await pageA.reload();
    await expect(pageA.getByRole("heading", { name: jobName })).toBeVisible();
    await expect(pageA.locator(".status", { hasText: "SUCCEEDED" })).toBeVisible();
    await pageA.getByRole("button", { name: "Logs" }).click();
    await expect(pageA.locator("pre")).toContainText(marker);

    const pageB = await contextB.newPage();
    await register(pageB, userB);

    const listB = await contextB.request.get(
      `/api/jobs?q=${encodeURIComponent(runId)}&size=100`,
    );
    expect(listB.status()).toBe(200);
    expect(((await listB.json()) as JobPage).items).toEqual([]);

    await pageB.goto(`/#/jobs/${jobId}`);
    await expect(
      pageB.getByRole("heading", { name: "Unable to load data" }),
    ).toBeVisible();
    await expect(pageB.getByText(jobName)).toHaveCount(0);

    for (const path of [
      `/api/jobs/${jobId}`,
      `/api/jobs/${jobId}/attempts`,
      `/api/jobs/${jobId}/events`,
      `/api/jobs/${jobId}/attempts/${attempts[0].attemptId}/logs/stdout`,
    ]) {
      expect((await contextB.request.get(path)).status(), path).toBe(404);
    }

    const cancelB = await postWithCsrf(
      contextB.request,
      `/api/jobs/${jobId}/cancel`,
      { reason: `Cross-owner probe ${runId}` },
    );
    expect(cancelB.status()).toBe(404);

    for (const path of [
      `/api/search?q=${encodeURIComponent(runId)}&limit=20`,
      "/api/activity?limit=50",
    ]) {
      const response = await contextB.request.get(path);
      expect(response.status(), path).toBe(200);
      const body = JSON.stringify(await response.json());
      expect(body, path).not.toContain(jobId);
      expect(body, path).not.toContain(jobName);
    }

    expect((await job(contextA.request, jobId)).status).toBe("SUCCEEDED");
  } finally {
    // The product has no destructive user/job deletion API. Cancel only this
    // run's nonterminal jobs, log out, and retain uniquely named terminal audit
    // records in PostgreSQL instead of bypassing application ownership rules.
    await cancelNonterminalRunJobs(contextA.request, runId).catch(() => undefined);
    await cancelNonterminalRunJobs(contextB.request, runId).catch(() => undefined);
    await logout(contextA.request).catch(() => undefined);
    await logout(contextB.request).catch(() => undefined);
    // Playwright owns the worker browser and closes every remaining context
    // after trace/video collection. Closing custom contexts here races trace
    // artifact collection on Windows.
  }
});
