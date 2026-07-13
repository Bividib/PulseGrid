import { apiRequest } from "./client";
import type { Cluster, Worker } from "./contracts";
export const topologyApi = {
  clusters: () => apiRequest<Cluster[]>("/api/clusters"),
  cluster: (id: string) => apiRequest<Cluster>(`/api/clusters/${id}`),
  clusterWorkers: (id: string) =>
    apiRequest<Worker[]>(`/api/clusters/${id}/workers`),
  workers: () => apiRequest<Worker[]>("/api/workers"),
  worker: (id: string) => apiRequest<Worker>(`/api/workers/${id}`),
};
