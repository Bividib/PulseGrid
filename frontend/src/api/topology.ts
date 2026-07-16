import { apiRequest } from "./client";
import type { Cluster, JobPage, Worker } from "./contracts";
export const topologyApi = {
  clusters: () => apiRequest<Cluster[]>("/api/clusters"),
  cluster: (id: string) => apiRequest<Cluster>(`/api/clusters/${id}`),
  clusterWorkers: (id: string) =>
    apiRequest<Worker[]>(`/api/clusters/${id}/workers`),
  clusterJobs: (id: string, page = 0, size = 10) =>
    apiRequest<JobPage>(`/api/clusters/${id}/jobs?page=${page}&size=${size}`),
  workers: () => apiRequest<Worker[]>("/api/workers"),
  worker: (id: string) => apiRequest<Worker>(`/api/workers/${id}`),
};
