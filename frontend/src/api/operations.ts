import { apiRequest } from "./client";
export type SearchItem = { id: string; label: string; kind: "job" | "cluster" | "worker" };
export type Activity = { eventId: string; jobId: string; eventType: string; jobName: string; createdAt: string };
export type DashboardSummary = { totalJobs: number; activeJobs: number; queuedJobs: number; terminalJobs: number; healthyClusters: number; totalClusters: number; healthyWorkers: number; totalWorkers: number; generatedAt: string };
export const operationsApi = {
  search: (q: string, signal?: AbortSignal) => apiRequest<{ jobs: SearchItem[]; clusters: SearchItem[]; workers: SearchItem[] }>(`/api/search?q=${encodeURIComponent(q)}&limit=8`, { signal }),
  activity: () => apiRequest<Activity[]>("/api/activity?limit=20"),
  summary: () => apiRequest<DashboardSummary>("/api/dashboard/summary"),
};
