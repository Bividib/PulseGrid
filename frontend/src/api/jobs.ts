import { apiRequest } from "./client";
import type { Attempt, Event, JobDetail, JobPage } from "./contracts";
export const jobsApi = {
  list: (search: string) => apiRequest<JobPage>(`/api/jobs${search}`),
  detail: (id: string) => apiRequest<JobDetail>(`/api/jobs/${id}`),
  attempts: (id: string) => apiRequest<Attempt[]>(`/api/jobs/${id}/attempts`),
  events: (id: string) => apiRequest<Event[]>(`/api/jobs/${id}/events`),
  logs: (j: string, a: string, s: "stdout" | "stderr") =>
    apiRequest<{ available: boolean; lines: string[] }>(
      `/api/jobs/${j}/attempts/${a}/logs/${s}?maxLines=200`,
    ),
  tagSuggestions: (query = "", limit = 30) =>
    apiRequest<{ keys: string[]; values: Record<string, string[]> }>(
      `/api/jobs/tag-suggestions?query=${encodeURIComponent(query)}&limit=${limit}`,
    ),
  submit: (body: unknown) =>
    apiRequest<{ jobId: string }>("/api/jobs", {
      method: "POST",
      body: JSON.stringify(body),
    }),
  cancel: (id: string) =>
    apiRequest(`/api/jobs/${id}/cancel`, {
      method: "POST",
      body: JSON.stringify({ reason: "Cancelled from dashboard" }),
    }),
};
