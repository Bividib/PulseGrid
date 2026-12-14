import {
  expect,
  test,
  type APIRequestContext,
  type Page,
} from "@playwright/test";
import { execFileSync } from "node:child_process";
import path from "node:path";

type JobSummary = { id: string; name: string; status: string; retryCount?: number; lastError?: string };
type JobPage = { items: JobSummary[] };
type Attempt = { attemptId: string; status: string; clusterId?: string; workerId?: string; workerName?: string; exitCode?: number; failureSummary?: string };
type JobEvent = { eventId: string; eventType: string; attemptId?: string };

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

function docker(...args: string[]) {
  return execFileSync("docker", args, {
    cwd: path.resolve(process.cwd(), ".."),
    encoding: "utf8",
  }).trim();
}

function postgres(query: string) {
  const container = docker("compose", "ps", "-q", "postgres");
  expect(container, "the retained PostgreSQL container must be running").toBeTruthy();
  const user = docker("exec", container, "printenv", "POSTGRES_USER");
  const database = docker("exec", container, "printenv", "POSTGRES_DB");
  return docker("exec", container, "psql", "-U", user, "-d", database, "-At", "-c", query);
}

function assertUuid(value: string) {
  expect(value).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i);
  return value;
}

function expectOrderedEvents(events: JobEvent[], expected: string[]) {
  let cursor = -1;
  for (const eventType of expected) {
    cursor = events.findIndex((event, index) => index > cursor && event.eventType === eventType);
    expect(cursor, `missing ordered durable event ${eventType}`).toBeGreaterThanOrEqual(0);
  }
}

async function assertReleasedAndPublished(jobId: string, attemptIds: string[]) {
  assertUuid(jobId);
  for (const attemptId of attemptIds) assertUuid(attemptId);
  await expect.poll(() => postgres(`SELECT count(*) FROM outbox_events WHERE aggregate_id='${jobId}' AND status<>'PUBLISHED'`), {
    message: "every outbox row for the flow should be published",
    timeout: 30_000,
  }).toBe("0");
  expect(Number(postgres(`SELECT count(*) FROM outbox_events WHERE aggregate_id='${jobId}'`))).toBeGreaterThan(0);
  expect(postgres(`SELECT count(*) FROM resource_allocations a JOIN job_attempts ja ON ja.id=a.job_attempt_id WHERE ja.job_id='${jobId}' AND a.active`)).toBe("0");
  for (const attemptId of attemptIds) {
    expect(docker("ps", "-aq", "--filter", `label=pulsegrid.attempt-id=${attemptId}`)).toBe("");
  }
}

async function submitFailure(request: APIRequestContext, runId: string) {
  const response = await postWithCsrf(request, "/api/jobs", {
    name: `live-failure-${runId}`,
    image: "alpine:3.20",
    command: "exit 7",
    regionMode: "ANY",
    requestedCpu: 1,
    requestedMemoryMb: 128,
    priority: 0,
    timeoutSeconds: 60,
    maxRetries: 1,
    environment: {},
    tags: { e2eRun: runId, outcome: "failure" },
  });
  expect(response.status()).toBe(202);
  const body = (await response.json()) as { jobId: string };
  return assertUuid(body.jobId);
}

async function advanceWizard(page: Page, nextHeading: string) {
  await page.evaluate(() => {
    const button = [...document.querySelectorAll("button")].find((candidate) => candidate.textContent?.trim() === "Next");
    if (!(button instanceof HTMLButtonElement)) throw new Error("Next button is unavailable.");
    button.click();
  });
  await expect(page.getByRole("heading", { name: nextHeading, exact: true })).toBeVisible();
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
  let failedJobId: string | undefined;

  try {
    const pageA = await contextA.newPage();
    await register(pageA, userA);
    const pageB = await contextB.newPage();
    const realtimeFramesB: string[] = [];
    pageB.on("websocket", (socket) => socket.on("framereceived", (event) => realtimeFramesB.push(String(event.payload))));
    await register(pageB, userB);

    await pageA.getByRole("link", { name: "New Job" }).click();
    await expect(pageA.getByRole("heading", { name: "Create Job" })).toBeVisible();
    await pageA.locator("#name").fill(jobName);
    await pageA.locator("#image").fill("alpine:3.20");
    await pageA.locator("#command").fill(`echo ${marker}`);
    await pageA.getByLabel("Tag key", { exact: true }).fill("e2eRun");
    await pageA.getByLabel("Tag value", { exact: true }).fill(runId);
    await pageA.getByRole("button", { name: "Add tag", exact: true }).click();
    await advanceWizard(pageA, "Resource requirements");
    await advanceWizard(pageA, "Execution");
    await advanceWizard(pageA, "Review and submit");
    const submission = pageA.waitForResponse((response) =>
      new URL(response.url()).pathname === "/api/jobs" && response.request().method() === "POST");
    await pageA.evaluate(() => {
      const button = [...document.querySelectorAll("button")].find((candidate) => candidate.textContent?.trim() === "Submit job");
      if (!(button instanceof HTMLButtonElement)) throw new Error("Submit job button is unavailable.");
      button.click();
    });
    const submissionResponse = await submission;
    expect(submissionResponse.status()).toBe(202);
    await expect(pageA).toHaveURL(/#\/jobs\/[0-9a-f-]+$/);
    jobId = pageA.url().match(/#\/jobs\/([0-9a-f-]+)$/)?.[1];
    expect(jobId, "submission must navigate to its durable job ID").toBeTruthy();
    expect((await submissionResponse.json() as { jobId: string }).jobId).toBe(jobId);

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
    expect(attempts[0].clusterId).toBeTruthy();
    expect(attempts[0].workerId).toBeTruthy();
    expect(attempts[0].workerName).toBeTruthy();

    const eventsResponse = await contextA.request.get(`/api/jobs/${jobId}/events`);
    expect(eventsResponse.status()).toBe(200);
    const events = (await eventsResponse.json()) as JobEvent[];
    expectOrderedEvents(events, ["job.queued", "job.routed", "attempt.assigned", "attempt.started", "attempt.completed"]);

    const logsResponse = await contextA.request.get(
      `/api/jobs/${jobId}/attempts/${attempts[0].attemptId}/logs/stdout?maxLines=20`,
    );
    expect(logsResponse.status()).toBe(200);
    expect(JSON.stringify(await logsResponse.json())).toContain(marker);
    const downloadResponse = await contextA.request.get(
      `/api/jobs/${jobId}/attempts/${attempts[0].attemptId}/logs/stdout/download`,
    );
    expect(downloadResponse.status()).toBe(200);
    expect(downloadResponse.headers()["content-disposition"]).toMatch(/^attachment; filename="pulsegrid-[a-f0-9-]+-stdout\.log"$/);
    expect(downloadResponse.headers()["x-pulsegrid-truncated"]).toBe("false");
    expect(await downloadResponse.text()).toContain(marker);

    await pageA.reload();
    await expect(pageA.getByRole("heading", { name: jobName })).toBeVisible();
    await expect(pageA.locator(".status", { hasText: "SUCCEEDED" }).first()).toBeVisible();

    await assertReleasedAndPublished(jobId, attempts.map((attempt) => attempt.attemptId));
    expect((await job(contextA.request, jobId)).status).toBe("SUCCEEDED");

    failedJobId = await submitFailure(contextA.request, runId);
    await expect.poll(async () => (await job(contextA.request, failedJobId!)).status, {
      message: "exit 7 should retry once and reach the configured dead-letter state",
      timeout: 180_000,
      intervals: [500, 1_000, 2_000, 5_000],
    }).toBe("DEAD_LETTER");
    const failedDetail = await job(contextA.request, failedJobId);
    expect(failedDetail.retryCount).toBe(1);
    expect(failedDetail.lastError).toBe("Execution exhausted its retry allowance.");
    expect(failedDetail.lastError).not.toContain(runId);
    const failedAttemptsResponse = await contextA.request.get(`/api/jobs/${failedJobId}/attempts`);
    expect(failedAttemptsResponse.status()).toBe(200);
    const failedAttempts = (await failedAttemptsResponse.json()) as Attempt[];
    expect(failedAttempts).toHaveLength(2);
    for (const attempt of failedAttempts) {
      expect(attempt.status).toBe("FAILED");
      expect(attempt.exitCode).toBe(7);
      expect(attempt.failureSummary).toBe("Execution exited with code 7.");
      expect(attempt.clusterId).toBeTruthy();
      expect(attempt.workerId).toBeTruthy();
    }
    const failedEventsResponse = await contextA.request.get(`/api/jobs/${failedJobId}/events`);
    expect(failedEventsResponse.status()).toBe(200);
    const failedEvents = (await failedEventsResponse.json()) as JobEvent[];
    expectOrderedEvents(failedEvents, ["job.queued", "attempt.failed", "job.retrying", "attempt.failed", "job.dead_lettered"]);
    expect(postgres(`SELECT count(*) FROM job_attempts WHERE job_id='${failedJobId}' AND exit_code=7 AND failure_reason='Container exited with status 7.'`)).toBe("2");
    await assertReleasedAndPublished(failedJobId, failedAttempts.map((attempt) => attempt.attemptId));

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
      `/api/jobs/${jobId}/attempts/${attempts[0].attemptId}/logs/stdout/download`,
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
      expect(body, path).not.toContain(failedJobId);
    }

    expect((await job(contextA.request, jobId)).status).toBe("SUCCEEDED");
    expect((await job(contextA.request, failedJobId)).status).toBe("DEAD_LETTER");
    expect(realtimeFramesB.join("\n")).not.toContain(jobId);
    expect(realtimeFramesB.join("\n")).not.toContain(failedJobId);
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

test("every signed-in user has controls, metrics, notifications, themes, and true worker restart", async ({ browser }) => {
  test.setTimeout(240_000);
  const runId = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  const employee = identity(runId, "a");
  const context = await browser.newContext();
  try {
    const page = await context.newPage();
    await register(page, employee);
    const initialMe = await context.request.get("/api/auth/me");
    const initialUser = await initialMe.json() as { id: string };
    assertUuid(initialUser.id);
    expect(postgres("SELECT count(*) FROM information_schema.columns WHERE table_name='users' AND column_name='operator'")).toBe("0");

    const clustersResponse = await context.request.get("/api/clusters");
    expect(clustersResponse.status()).toBe(200);
    const clusters = await clustersResponse.json() as Array<{ clusterId: string; status: string; runningAttemptCount: number }>;
    const cluster = clusters.find(candidate => candidate.status === "HEALTHY" && candidate.runningAttemptCount === 0);
    expect(cluster, "an idle healthy cluster is required for drain/resume proof").toBeTruthy();
    const drain = await postWithCsrf(context.request, `/api/clusters/${cluster!.clusterId}/drain`);
    expect(drain.status()).toBe(200);
    expect(await drain.json()).toMatchObject({ operationType: "CLUSTER_DRAIN", state: "SUCCEEDED" });
    const drained = await context.request.get(`/api/clusters/${cluster!.clusterId}`);
    expect(await drained.json()).toMatchObject({ status: "DRAINING" });
    const secondDrain = await postWithCsrf(context.request, `/api/clusters/${cluster!.clusterId}/drain`);
    expect(secondDrain.status()).toBe(200);
    expect(await secondDrain.json()).toMatchObject({ state: "SUCCEEDED" });
    const resume = await postWithCsrf(context.request, `/api/clusters/${cluster!.clusterId}/resume`);
    expect(resume.status()).toBe(200);
    expect(await resume.json()).toMatchObject({ operationType: "CLUSTER_RESUME", state: "SUCCEEDED" });

    const workersResponse = await context.request.get("/api/workers");
    expect(workersResponse.status()).toBe(200);
    const workers = await workersResponse.json() as Array<{ workerId: string; workerSessionId: string; busy: boolean; stale: boolean; status: string }>;
    const worker = workers.find(candidate => !candidate.busy && !candidate.stale && ["READY", "HEALTHY"].includes(candidate.status));
    expect(worker, "an idle fresh worker is required for restart proof").toBeTruthy();
    const restart = await postWithCsrf(context.request, `/api/workers/${worker!.workerId}/restart`);
    expect(restart.status()).toBe(200);
    const restartOperation = await restart.json() as { id: string; state: string };
    expect(restartOperation.state).toBe("RUNNING");
    await expect.poll(async () => {
      const response = await context.request.get(`/api/administration/operations/${restartOperation.id}`);
      return (await response.json() as { state: string }).state;
    }, { timeout: 90_000, intervals: [500, 1_000, 2_000] }).toBe("SUCCEEDED");
    await expect.poll(async () => {
      const response = await context.request.get(`/api/workers/${worker!.workerId}`);
      return (await response.json() as { workerSessionId: string }).workerSessionId;
    }, { timeout: 30_000 }).not.toBe(worker!.workerSessionId);

    const policyResponse = await context.request.get("/api/administration/scheduler-policies");
    expect(policyResponse.status()).toBe(200);
    const policy = await policyResponse.json() as { revision: number; jobPolicy: string; clusterPolicy: string; localPolicy: string };
    expect(postgres("SELECT job_policy FROM scheduler_policy_config WHERE singleton")).toBe(policy.jobPolicy);
    const changedJobPolicy = policy.jobPolicy === "fifo" ? "priority-aging" : "fifo";
    const policyToken = await csrf(context.request);
    const policyUpdate = await context.request.put("/api/administration/scheduler-policies", {
      data: { ...policy, jobPolicy: changedJobPolicy },
      headers: { [policyToken.headerName]: policyToken.token },
    });
    expect(policyUpdate.status()).toBe(200);
    const updatedPolicy = await policyUpdate.json() as { revision: number; jobPolicy: string };
    expect(updatedPolicy).toMatchObject({ revision: policy.revision + 1, jobPolicy: changedJobPolicy });
    expect(postgres(`SELECT job_policy FROM scheduler_policy_config WHERE singleton`)).toBe(changedJobPolicy);

    const settingsResponse = await context.request.get("/api/settings");
    const settings = await settingsResponse.json() as Record<string, unknown>;
    const themeToken = await csrf(context.request);
    const themeUpdate = await context.request.put("/api/settings", { data: { ...settings, theme: "dark" }, headers: { [themeToken.headerName]: themeToken.token } });
    expect(themeUpdate.status()).toBe(200);
    expect(await themeUpdate.json()).toMatchObject({ theme: "dark" });

    await expect.poll(async () => {
      const to = new Date(); const from = new Date(to.getTime() - 60 * 60 * 1000);
      const query = new URLSearchParams({ scopeType: "cluster", scopeId: cluster!.clusterId, metric: "cpu_used", from: from.toISOString(), to: to.toISOString(), resolutionSeconds: "60", maxPoints: "120" });
      const response = await context.request.get(`/api/administration/metrics?${query}`);
      return (await response.json() as { points: unknown[] }).points.length;
    }, { timeout: 30_000 }).toBeGreaterThan(0);

    await expect.poll(async () => {
      const response = await context.request.get("/api/notifications?size=50");
      const body = await response.json() as { items: Array<{ category: string }> };
      return body.items.filter(item => item.category === "ADMINISTRATION").length;
    }, { timeout: 30_000 }).toBeGreaterThanOrEqual(3);
  } finally {
    await logout(context.request).catch(() => undefined);
  }
});
