import { apiRequest } from "./client";
export type SearchItem = { id: string; label: string; kind: "job" | "cluster" | "worker" };
export type Activity = { eventId: string; jobId: string; eventType: string; jobName: string; createdAt: string };
export type DashboardSummary = { totalJobs: number; activeJobs: number; queuedJobs: number; terminalJobs: number; healthyClusters: number; totalClusters: number; healthyWorkers: number; totalWorkers: number; generatedAt: string };
export type BrokerStatus = {
  health: "HEALTHY" | "ATTENTION_REQUIRED" | "UNAVAILABLE" | "STALE";
  connection: "CONNECTED" | "UNAVAILABLE";
  messageVpn: string;
  vpnState: string;
  ingressRate: number;
  egressRate: number;
  queuedMessages: number;
  deliveryIncidents: number;
  connectedConsumers: number;
  expectedConsumers: number;
  uptimeSeconds: number | null;
  generatedAt: string;
  lastSuccessfulAt: string | null;
  stale: boolean;
  brokerManagerUrl: string;
};
export type BrokerQueue = {
  name: string;
  depth: number;
  consumers: number;
  type: string;
  state: string;
  deliveryIncident: boolean;
};
export type BrokerQueuePage = { items: BrokerQueue[]; brokerManagerUrl: string; generatedAt: string };
export type BrokerMessage = {
  messageId: string;
  correlationId?: string | null;
  currentQueue: string;
  originalDestination?: string | null;
  destination: string;
  messageType: string;
  receivedAt: string;
  deliveryCount: number;
  payloadSize: number;
  payload: string;
  jsonPayload: boolean;
  jobId?: string | null;
  attemptId?: string | null;
  worker?: string | null;
  region?: string | null;
  properties: Record<string, string>;
  state: string;
  retryAllowed: boolean;
  retryReason: string;
  suggestedDestination?: string | null;
};
export type BrokerMessagePage = { items: BrokerMessage[]; page: number; size: number; totalItems: number; totalPages: number; truncated: boolean };
export type BrokerOperation = { status: "SUCCEEDED" | "PARTIAL_SUCCESS"; message: string; manualCleanupRequired: boolean };
export const operationsApi = {
  search: (q: string, signal?: AbortSignal) => apiRequest<{ jobs: SearchItem[]; clusters: SearchItem[]; workers: SearchItem[] }>(`/api/search?q=${encodeURIComponent(q)}&limit=8`, { signal }),
  activity: () => apiRequest<Activity[]>("/api/activity?limit=20"),
  summary: () => apiRequest<DashboardSummary>("/api/dashboard/summary"),
  brokerStatus: (refresh = false) => apiRequest<BrokerStatus>(`/api/administration/broker-status${refresh ? "?refresh=true" : ""}`),
  brokerQueues: (q = "") => apiRequest<BrokerQueuePage>(`/api/broker/queues?q=${encodeURIComponent(q)}`),
  brokerMessages: (queue: string, q: string, type: string, page: number, size = 20) =>
    apiRequest<BrokerMessagePage>(`/api/broker/queues/${encodeURIComponent(queue)}/messages?q=${encodeURIComponent(q)}&type=${encodeURIComponent(type)}&page=${page}&size=${size}`),
  brokerMessage: (queue: string, messageId: string) =>
    apiRequest<BrokerMessage>(`/api/broker/queues/${encodeURIComponent(queue)}/messages/detail?messageId=${encodeURIComponent(messageId)}`),
  retryBrokerMessage: (queue: string, messageId: string, destinationQueue: string) =>
    apiRequest<BrokerOperation>(`/api/broker/queues/${encodeURIComponent(queue)}/messages/retry`, { method: "POST", body: JSON.stringify({ messageId, destinationQueue }) }),
  deleteBrokerMessage: (queue: string, messageId: string) =>
    apiRequest<BrokerOperation>(`/api/broker/queues/${encodeURIComponent(queue)}/messages?messageId=${encodeURIComponent(messageId)}`, { method: "DELETE" }),
};
