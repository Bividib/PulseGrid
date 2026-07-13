export type ApiJobSummary = {
  id: string;
  name: string;
  image: string;
  command: string;
  preferredRegion?: string | null;
  regionMode?: string | null;
  priority?: number;
  status: string;
  queuedAt?: string | null;
  queued_at?: string | null;
  startedAt?: string | null;
  started_at?: string | null;
  finishedAt?: string | null;
  finished_at?: string | null;
};

export type ApiJobDetail = ApiJobSummary & {
  submissionId?: string;
  requestedCpu: number;
  requestedMemoryMb: number;
  requestedVramMb?: number | null;
  timeoutSeconds: number;
  maxRetries: number;
  retryCount: number;
  scheduledFor?: string | null;
  nextRetryAt?: string | null;
  routedAt?: string | null;
  lastError?: string | null;
};

export type ApiJobAttempt = {
  attemptId: string;
  jobId: string;
  attemptNumber: number;
  status: string;
  clusterId?: string | null;
  clusterName?: string | null;
  region?: string | null;
  workerId?: string | null;
  workerName?: string | null;
  leaseExpiresAt?: string | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  exitCode?: number | null;
  failureReason?: string | null;
  stdoutLog: boolean;
  stderrLog: boolean;
  artifacts: boolean;
};

export type ApiJobEvent = {
  eventId: string;
  jobId: string;
  attemptId?: string | null;
  eventType: string;
  payload: Record<string, unknown>;
  createdAt: string;
};

export type ApiJobLogTail = {
  jobId: string;
  attemptId: string;
  stream: string;
  available: boolean;
  maxLines: number;
  lines: string[];
};

export type ApiCluster = {
  clusterId: string;
  name: string;
  region: string;
  status: string;
  totalCpu?: number | null;
  totalMemoryMb?: number | null;
  totalVramMb?: number | null;
  lastCapacityReportAt?: string | null;
};

export type ApiWorker = {
  workerId: string;
  workerSessionId?: string | null;
  clusterId: string;
  workerName: string;
  region: string;
  heartbeatSequence: number;
  status: string;
  stale: boolean;
  totalCpu: number;
  totalMemoryMb: number;
  totalVramMb?: number | null;
  availableCpu: number;
  availableMemoryMb: number;
  availableVramMb?: number | null;
  runningAttemptId?: string | null;
  tags: Record<string, string>;
  observedAt?: string | null;
  receivedAt?: string | null;
};

export type SubmitJobPayload = {
  userId: string;
  name: string;
  image: string;
  command: string;
  environment: Record<string, string>;
  preferredRegion: string | null;
  regionMode: string;
  requestedCpu: number;
  requestedMemoryMb: number;
  requestedVramMb: number | null;
  priority: number;
  timeoutSeconds: number;
  maxRetries: number;
  estimatedRuntimeSeconds: number | null;
  scheduledFor: string | null;
  tags: Record<string, string>;
};

export type ApiErrorResponse = {
  code?: string;
  message?: string;
  fields?: Record<string, string>;
};

export class ApiError extends Error {
  readonly status: number;
  readonly body?: ApiErrorResponse;

  constructor(status: number, body?: ApiErrorResponse) {
    super(body?.message || `Request failed with status ${status}`);
    this.status = status;
    this.body = body;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, init);
  if (!response.ok) {
    let body: ApiErrorResponse | undefined;
    try {
      body = await response.json();
    } catch {
      body = undefined;
    }
    throw new ApiError(response.status, body);
  }
  return response.json() as Promise<T>;
}

export function listJobs() {
  return request<ApiJobSummary[]>("/api/jobs");
}

export function getJob(jobId: string) {
  return request<ApiJobDetail>(`/api/jobs/${jobId}`);
}

export function listJobAttempts(jobId: string) {
  return request<ApiJobAttempt[]>(`/api/jobs/${jobId}/attempts`);
}

export function listJobEvents(jobId: string) {
  return request<ApiJobEvent[]>(`/api/jobs/${jobId}/events`);
}

export function tailAttemptLog(jobId: string, attemptId: string, stream: "stdout" | "stderr", maxLines = 80) {
  return request<ApiJobLogTail>(`/api/jobs/${jobId}/attempts/${attemptId}/logs/${stream}?maxLines=${maxLines}`);
}

export function submitJob(payload: SubmitJobPayload) {
  return request<{ submissionId: string; jobId: string; status: string }>("/api/jobs", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
}

export function cancelJob(jobId: string, reason = "Cancelled from dashboard") {
  return request<{ status: string; jobId: string }>("/api/jobs/" + jobId + "/cancel", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ reason }),
  });
}

export function listClusters() {
  return request<ApiCluster[]>("/api/clusters");
}

export function listWorkers() {
  return request<ApiWorker[]>("/api/workers");
}
