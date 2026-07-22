import { apiRequest } from "./client";
import type {
  Cluster,
  ClusterConfiguration,
  ConfigurationActivityPage,
  ClusterPerformance,
  ClusterQueuePage,
  JobPage,
  MetricSeries,
  Worker,
  WorkerConfiguration,
  WorkerDetail,
  WorkerLogTail,
} from "./contracts";
export const topologyApi = {
  clusters: () => apiRequest<Cluster[]>("/api/clusters"),
  cluster: (id: string) => apiRequest<Cluster>(`/api/clusters/${id}`),
  clusterWorkers: (id: string) =>
    apiRequest<Worker[]>(`/api/clusters/${id}/workers`),
  clusterJobs: (id: string, page = 0, size = 10) =>
    apiRequest<JobPage>(`/api/clusters/${id}/jobs?page=${page}&size=${size}`),
  clusterQueue: (
    id: string,
    filters: {
      q?: string;
      priority?: string;
      resources?: string;
      jobType?: string;
      sort?: string;
      page?: number;
      size?: number;
    },
  ) => {
    const query = new URLSearchParams({
      q: filters.q ?? "",
      priority: filters.priority ?? "all",
      resources: filters.resources ?? "all",
      jobType: filters.jobType ?? "all",
      sort: filters.sort ?? "oldest",
      page: String(filters.page ?? 0),
      size: String(filters.size ?? 10),
    });
    return apiRequest<ClusterQueuePage>(
      `/api/clusters/${id}/queue?${query.toString()}`,
    );
  },
  clusterPerformance: (
    id: string,
    from: Date,
    to: Date,
    metric: string,
  ) => {
    const query = new URLSearchParams({
      from: from.toISOString(),
      to: to.toISOString(),
      metric,
    });
    return apiRequest<ClusterPerformance>(
      `/api/clusters/${id}/performance?${query.toString()}`,
    );
  },
  clusterConfiguration: (id: string) =>
    apiRequest<ClusterConfiguration>(`/api/clusters/${id}/configuration`),
  clusterConfigurationActivity: (id: string, q: string, page: number, size = 10) => {
    const query = new URLSearchParams({ q, page: String(page), size: String(size) });
    return apiRequest<ConfigurationActivityPage>(`/api/clusters/${id}/configuration/activity?${query}`);
  },
  updateClusterConfiguration: (
    id: string,
    value: { name: string; description: string },
  ) =>
    apiRequest<ClusterConfiguration>(`/api/clusters/${id}/configuration`, {
      method: "PATCH",
      body: JSON.stringify(value),
    }),
  addClusterWorker: (
    id: string,
    value: {
      name: string;
      cpu: number;
      memoryMb: number;
      vramMb: number;
      notes: string;
      startOnSubmit: boolean;
    },
  ) =>
    apiRequest<ClusterConfiguration>(`/api/clusters/${id}/workers`, {
      method: "POST",
      body: JSON.stringify(value),
    }),
  setClusterWorkerRouting: (
    clusterId: string,
    workerId: string,
    enabled: boolean,
  ) =>
    apiRequest<ClusterConfiguration>(
      `/api/clusters/${clusterId}/workers/${workerId}/routing`,
      { method: "PATCH", body: JSON.stringify({ enabled }) },
    ),
  removeClusterWorker: (clusterId: string, workerId: string) =>
    apiRequest<ClusterConfiguration>(
      `/api/clusters/${clusterId}/workers/${workerId}`,
      { method: "DELETE" },
    ),
  workers: () => apiRequest<Worker[]>("/api/workers"),
  worker: (id: string) => apiRequest<Worker>(`/api/workers/${id}`),
  workerDetail: (id: string) => apiRequest<WorkerDetail>(`/api/workers/${id}/detail`),
  workerConfiguration: (id: string) =>
    apiRequest<WorkerConfiguration>(`/api/workers/${id}/configuration`),
  workerConfigurationActivity: (id: string, q: string, page: number, size = 10) => {
    const query = new URLSearchParams({ q, page: String(page), size: String(size) });
    return apiRequest<ConfigurationActivityPage>(`/api/workers/${id}/configuration/activity?${query}`);
  },
  updateWorkerConfiguration: (
    id: string,
    value: { displayLabel: string; notes: string; startOnBoot: boolean; tags: Record<string, string> },
  ) => apiRequest<WorkerConfiguration>(`/api/workers/${id}/configuration`, {
    method: "PATCH",
    body: JSON.stringify(value),
  }),
  drainWorker: (id: string) => apiRequest<WorkerConfiguration>(`/api/workers/${id}/drain`, { method: "POST" }),
  enableWorker: (id: string) => apiRequest<WorkerConfiguration>(`/api/workers/${id}/enable`, { method: "POST" }),
  startWorker: (id: string) => apiRequest<WorkerConfiguration>(`/api/workers/${id}/start`, { method: "POST" }),
  killWorker: (id: string) => apiRequest<WorkerConfiguration>(`/api/workers/${id}/kill`, { method: "POST" }),
  workerLogs: (id: string, maxLines = 100) =>
    apiRequest<WorkerLogTail>(`/api/workers/${id}/logs?maxLines=${maxLines}`),
  workerMetric: (id: string, metric: string, from: Date, to: Date, resolutionSeconds: number) => {
    const query = new URLSearchParams({
      scopeType: "worker", scopeId: id, metric,
      from: from.toISOString(), to: to.toISOString(),
      resolutionSeconds: String(resolutionSeconds), maxPoints: "360",
    });
    return apiRequest<MetricSeries>(`/api/administration/metrics?${query.toString()}`);
  },
};
