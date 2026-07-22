import type { CSSProperties, ReactNode } from "react";
import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Link,
  useLocation,
  useNavigate,
  useParams,
  useSearchParams,
} from "react-router-dom";
import {
  ArrowRight,
  CircuitBoard,
  Cpu,
  Ellipsis,
  MemoryStick,
  Network,
  RotateCw,
  Search,
  Server,
} from "lucide-react";
import type { Cluster, Job, Worker } from "../api/contracts";
import { topologyApi } from "../api/topology";
import { administrationApi } from "../api/administration";
import { DataTable, type DataColumn } from "../components/data/DataTable";
import { FilterBar } from "../components/data/FilterBar";
import { Pagination } from "../components/data/Pagination";
import { ProgressBar } from "../components/ui/ProgressBar";
import { StatusBadge } from "../components/ui/StatusBadge";
import { RegionLabel, regionFlag } from "../components/ui/RegionLabel";
import { formatDate, formatDateTime, formatTime } from "../lib/format";
import { qk } from "../lib/queryKeys";
import { Empty, ErrorState, Loading } from "./States";
import { ClusterQueueTab } from "../features/clusters/ClusterQueueTab";
import { ClusterMetricsTab } from "../features/clusters/ClusterMetricsTab";
import { ClusterConfigurationTab } from "../features/clusters/ClusterConfigurationTab";
import {
  ContextualBackLink,
  navigationState,
} from "../components/navigation/ContextualBackLink";

const used = (total?: number | null, available?: number | null) =>
  Math.max(0, (total ?? 0) - (available ?? 0));
const percent = (value?: number | null, total?: number | null) =>
  total ? Math.round(((value ?? 0) / total) * 100) : 0;
const age = (value?: string) =>
  value
    ? `${Math.max(0, Math.round((Date.now() - new Date(value).getTime()) / 1000))}s ago`
    : "Never";
const memory = (value?: number | null) =>
  value == null
    ? "—"
    : value >= 1024
      ? `${(value / 1024).toFixed(value % 1024 ? 1 : 0)} GiB`
      : `${value} MB`;
function update(
  params: URLSearchParams,
  setParams: ReturnType<typeof useSearchParams>[1],
  key: string,
  value: string,
) {
  const next = new URLSearchParams(params);
  value ? next.set(key, value) : next.delete(key);
  next.set("page", "0");
  setParams(next);
}

function ClusterTable({ rows }: { rows: Cluster[] }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const all = rows.length > 0 && rows.every((c) => selected.has(c.clusterId));
  const select = (id: string, checked: boolean) =>
    setSelected((current) => {
      const next = new Set(current);
      checked ? next.add(id) : next.delete(id);
      return next;
    });
  const columns: DataColumn<Cluster>[] = [
    {
      key: "select",
      header: (
        <input
          className="row-check"
          aria-label="Select all clusters"
          type="checkbox"
          checked={all}
          onChange={(e) =>
            setSelected(
              e.target.checked
                ? new Set(rows.map((c) => c.clusterId))
                : new Set(),
            )
          }
        />
      ),
      cell: (c) => (
        <input
          className="row-check"
          aria-label={`Select ${c.name}`}
          type="checkbox"
          checked={selected.has(c.clusterId)}
          onChange={(e) => select(c.clusterId, e.target.checked)}
        />
      ),
    },
    {
      key: "name",
      header: "Cluster Name",
      cell: (c) => (
        <span className="entity-identity">
          <i className="row-entity-icon">
            <Server size={19} />
          </i>
          <span>
            <Link to={`/clusters/${c.clusterId}`} state={navigationState(location, "Clusters")}>{c.name}</Link>
            <small>{c.region}</small>
          </span>
        </span>
      ),
    },
    {
      key: "region",
      header: "Region",
      cell: (c) => (
        <span>
          <RegionLabel region={c.region} />
          <small>Regional pool</small>
        </span>
      ),
    },
    {
      key: "status",
      header: "Status",
      cell: (c) => (
        <StatusBadge
          status={c.capacityStale ? "DEGRADED" : c.status}
          label={
            c.capacityStale
              ? "Degraded"
              : c.status[0] + c.status.slice(1).toLowerCase()
          }
        />
      ),
    },
    { key: "workers", header: "Workers", cell: (c) => c.workerCount },
    {
      key: "cpu",
      header: "Available CPU",
      cell: (c) => {
        const available = percent(
          c.availableCpu,
          c.workerTotalCpu ?? c.totalCpu,
        );
        return (
          <span className="capacity-cell">
            <b>{c.availableCpu ?? 0} vCPU</b>
            <small>{available}% available</small>
            <i><b style={{ width: `${available}%` }} /></i>
          </span>
        );
      },
    },
    {
      key: "memory",
      header: "Memory",
      cell: (c) => {
        const available = percent(
          c.availableMemoryMb,
          c.workerTotalMemoryMb ?? c.totalMemoryMb,
        );
        return (
          <span className="capacity-cell">
            <b>{memory(c.availableMemoryMb)}</b>
            <small>{available}% available</small>
            <i><b style={{ width: `${available}%` }} /></i>
          </span>
        );
      },
    },
    {
      key: "running",
      header: "Running Jobs",
      cell: (c) => c.runningAttemptCount,
    },
    {
      key: "report",
      header: "Last Capacity Report",
      cell: (c) => (
        <time>
          {formatDate(c.lastCapacityReportAt)}
          <small>{formatTime(c.lastCapacityReportAt)}</small>
        </time>
      ),
    },
  ];
  return (
    <DataTable
      rows={rows}
      columns={columns}
      rowKey={(c) => c.clusterId}
      caption="Regional clusters"
      onRowActivate={(cluster) => navigate(`/clusters/${cluster.clusterId}`, { state: navigationState(location, "Clusters") })}
    />
  );
}

export function ClustersPage() {
  const [params, setParams] = useSearchParams();
  const query = useQuery({
    queryKey: qk.clusters,
    queryFn: topologyApi.clusters,
  });
  if (query.isLoading) return <Loading />;
  if (query.isError) return <ErrorState retry={() => query.refetch()} />;
  const all = query.data ?? [],
    term = (params.get("q") ?? "").toLowerCase();
  const filtered = all.filter(
    (c) =>
      (!term || `${c.name} ${c.region}`.toLowerCase().includes(term)) &&
      (!params.get("region") || c.region === params.get("region")) &&
      (!params.get("status") || c.status === params.get("status")) &&
      (!params.get("capacity") ||
        (params.get("capacity") === "stale") === c.capacityStale),
  );
  const totalPages = Math.ceil(filtered.length / 10),
    page = Math.min(+(params.get("page") ?? 0), Math.max(0, totalPages - 1)),
    rows = filtered.slice(page * 10, page * 10 + 10);
  return (
    <main className="page topology-list-page clusters-page">
      <header className="page-title">
        <div>
          <h1>Clusters</h1>
          <p>Browse regions, health, and capacity</p>
        </div>
      </header>
      <FilterBar onSubmit={(e) => e.preventDefault()}>
        <label className="search-field">
          <span className="sr-only">Search clusters</span>
          <Search size={18} />
          <input
            aria-label="Search clusters"
            placeholder="Search clusters…"
            value={params.get("q") ?? ""}
            onChange={(e) => update(params, setParams, "q", e.target.value)}
          />
        </label>
        <label>
          <span className="sr-only">Region</span>
          <select
            aria-label="Region"
            value={params.get("region") ?? ""}
            onChange={(e) =>
              update(params, setParams, "region", e.target.value)
            }
          >
            <option value="">Region</option>
            {[...new Set(all.map((c) => c.region))].map((region) => (
              <option key={region}>
                {regionFlag(region)} {region}
              </option>
            ))}
          </select>
        </label>
        <label>
          <span className="sr-only">Status</span>
          <select
            aria-label="Status"
            value={params.get("status") ?? ""}
            onChange={(e) =>
              update(params, setParams, "status", e.target.value)
            }
          >
            <option value="">Status</option>
            <option>HEALTHY</option>
            <option>DEGRADED</option>
            <option>UNHEALTHY</option>
          </select>
        </label>
        <label>
          <span className="sr-only">Capacity</span>
          <select
            aria-label="Capacity"
            value={params.get("capacity") ?? ""}
            onChange={(e) =>
              update(params, setParams, "capacity", e.target.value)
            }
          >
            <option value="">Capacity</option>
            <option value="fresh">Fresh</option>
            <option value="stale">Stale</option>
          </select>
        </label>
        <span className="filter-spacer" />
        <button
          className="clear-filters"
          type="button"
          onClick={() => setParams({})}
        >
          Clear filters
        </button>
      </FilterBar>
      {rows.length ? (
        <ClusterTable rows={rows} />
      ) : (
        <Empty text="No clusters match these filters." />
      )}
      <div className="table-footer">
        <span>
          Showing {rows.length ? 1 + page * 10 : 0} to{" "}
          {Math.min((page + 1) * 10, filtered.length)} of {filtered.length}{" "}
          clusters
        </span>
        <Pagination
          page={page}
          totalPages={totalPages}
          onChange={(value) => {
            const next = new URLSearchParams(params);
            next.set("page", String(value));
            setParams(next);
          }}
        />
      </div>
    </main>
  );
}

function WorkerTable({
  rows,
  clusterNames = {},
  originLabel = "Workers",
}: {
  rows: Worker[];
  clusterNames?: Record<string, string>;
  originLabel?: string;
}) {
  const navigate = useNavigate();
  const location = useLocation();
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const all = rows.length > 0 && rows.every((w) => selected.has(w.workerId));
  const select = (id: string, checked: boolean) =>
    setSelected((current) => {
      const next = new Set(current);
      checked ? next.add(id) : next.delete(id);
      return next;
    });
  const columns: DataColumn<Worker>[] = [
    {
      key: "select",
      header: (
        <input
          className="row-check"
          aria-label="Select all workers"
          type="checkbox"
          checked={all}
          onChange={(e) =>
            setSelected(
              e.target.checked
                ? new Set(rows.map((w) => w.workerId))
                : new Set(),
            )
          }
        />
      ),
      cell: (w) => (
        <input
          className="row-check"
          aria-label={`Select ${w.workerName}`}
          type="checkbox"
          checked={selected.has(w.workerId)}
          onChange={(e) => select(w.workerId, e.target.checked)}
        />
      ),
    },
    {
      key: "name",
      header: "Worker",
      cell: (w) => (
        <span className="entity-identity">
          <i className="row-entity-icon">
            <Network size={19} />
          </i>
          <span>
            <Link to={`/workers/${w.workerId}`} state={navigationState(location, originLabel)}>{w.workerName}</Link>
          </span>
        </span>
      ),
    },
    {
      key: "cluster",
      header: "Cluster",
      cell: (w) => (
        <span className="metadata-button compact">
          {clusterNames[w.clusterId] ?? "View cluster"}
        </span>
      ),
    },
    {
      key: "region",
      header: "Region",
      cell: (w) => <RegionLabel region={w.region} />,
    },
    {
      key: "status",
      header: "Status",
      cell: (w) => (
        <StatusBadge status={w.status} label={w.status.toLowerCase().replaceAll("_", " ").replace(/(^|\s)\S/g, match => match.toUpperCase())} />
      ),
    },
    {
      key: "cpu",
      header: "CPU",
      cell: (w) => (
        <span className="capacity-cell">
          <b>{percent(used(w.totalCpu, w.availableCpu), w.totalCpu)}% used</b>
          <small>
            {w.availableCpu} / {w.totalCpu} available
          </small>
          <i>
            <b
              style={{
                width: `${percent(used(w.totalCpu, w.availableCpu), w.totalCpu)}%`,
              }}
            />
          </i>
        </span>
      ),
    },
    {
      key: "memory",
      header: "Memory",
      cell: (w) => (
        <span className="capacity-cell">
          <b>
            {percent(
              used(w.totalMemoryMb, w.availableMemoryMb),
              w.totalMemoryMb,
            )}
            % used
          </b>
          <small>{memory(w.availableMemoryMb)} available</small>
          <i>
            <b
              style={{
                width: `${percent(used(w.totalMemoryMb, w.availableMemoryMb), w.totalMemoryMb)}%`,
              }}
            />
          </i>
        </span>
      ),
    },
    {
      key: "availability",
      header: "Availability",
      cell: (w) => (w.busy ? "Busy" : "Available"),
    },
    {
      key: "heartbeat",
      header: "Last Heartbeat",
      cell: (w) => (
        <span>
          {age(w.receivedAt)}
          <small>{formatTime(w.receivedAt)}</small>
        </span>
      ),
    },
  ];
  return (
    <DataTable
      rows={rows}
      columns={columns}
      rowKey={(w) => w.workerId}
      caption="Workers"
      onRowActivate={(worker) => navigate(`/workers/${worker.workerId}`, { state: navigationState(location, originLabel) })}
    />
  );
}

export function WorkersPage() {
  const [params, setParams] = useSearchParams();
  const query = useQuery({
    queryKey: qk.workers,
    queryFn: topologyApi.workers,
  });
  const clusters = useQuery({
    queryKey: qk.clusters,
    queryFn: topologyApi.clusters,
  });
  if (query.isLoading) return <Loading />;
  if (query.isError) return <ErrorState retry={() => query.refetch()} />;
  const all = query.data ?? [],
    term = (params.get("q") ?? "").toLowerCase();
  const rows = all.filter(
    (w) =>
      (!term || w.workerName.toLowerCase().includes(term)) &&
      (!params.get("region") || w.region === params.get("region")) &&
      (!params.get("cluster") || w.clusterId === params.get("cluster")) &&
      (!params.get("health") || w.status === params.get("health")) &&
      (!params.get("availability") ||
        (params.get("availability") === "busy") === w.busy),
  );
  return (
    <main className="page topology-list-page">
      <header className="page-title">
        <div>
          <h1>Workers</h1>
          <p>Monitor worker health, capacity, and availability</p>
        </div>
      </header>
      <FilterBar onSubmit={(e) => e.preventDefault()}>
        <label className="search-field">
          <span className="sr-only">Search workers</span>
          <Search size={18} />
          <input
            aria-label="Search workers"
            placeholder="Search workers…"
            value={params.get("q") ?? ""}
            onChange={(e) => update(params, setParams, "q", e.target.value)}
          />
        </label>
        <label>
          <span className="sr-only">Region</span>
          <select
            aria-label="Region"
            value={params.get("region") ?? ""}
            onChange={(e) =>
              update(params, setParams, "region", e.target.value)
            }
          >
            <option value="">Region</option>
            {[...new Set(all.map((w) => w.region))].map((region) => (
              <option key={region}>
                {regionFlag(region)} {region}
              </option>
            ))}
          </select>
        </label>
        <label>
          <span className="sr-only">Cluster</span>
          <select
            aria-label="Cluster"
            value={params.get("cluster") ?? ""}
            onChange={(e) =>
              update(params, setParams, "cluster", e.target.value)
            }
          >
            <option value="">Cluster</option>
            {clusters.data?.map((c) => (
              <option key={c.clusterId} value={c.clusterId}>
                {c.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          <span className="sr-only">Worker state</span>
          <select
            aria-label="Health"
            value={params.get("health") ?? ""}
            onChange={(e) =>
              update(params, setParams, "health", e.target.value)
            }
          >
            <option value="">Worker state</option>
            <option>READY</option>
            <option>STARTING</option>
            <option>DRAINING</option>
            <option>DRAINED</option>
            <option>RESTART_QUEUED</option>
            <option>RESTARTING</option>
            <option>KILLING</option>
            <option>KILLED</option>
            <option>OFFLINE</option>
            <option>UNKNOWN</option>
            <option>UNHEALTHY</option>
          </select>
        </label>
        <label>
          <span className="sr-only">Availability</span>
          <select
            aria-label="Availability"
            value={params.get("availability") ?? ""}
            onChange={(e) =>
              update(params, setParams, "availability", e.target.value)
            }
          >
            <option value="">Availability</option>
            <option value="available">Available</option>
            <option value="busy">Busy</option>
          </select>
        </label>
        <button
          className="clear-filters"
          type="button"
          onClick={() => setParams({})}
        >
          Clear filters
        </button>
      </FilterBar>
      {rows.length ? (
        <WorkerTable
          rows={rows}
          clusterNames={Object.fromEntries(
            (clusters.data ?? []).map((cluster) => [
              cluster.clusterId,
              cluster.name,
            ]),
          )}
        />
      ) : (
        <Empty text="No workers match these filters." />
      )}
      <div className="table-footer">
        <span>
          Showing {rows.length} of {all.length} workers
        </span>
      </div>
    </main>
  );
}

function MiniJobs({ rows, originLabel = "Jobs" }: { rows: Job[]; originLabel?: string }) {
  const location = useLocation();
  return (
    <div className="mini-table">
      <div className="mini-head">
        <span>Name</span>
        <span>Status</span>
        <span>Duration</span>
        <span>Started</span>
      </div>
      {rows.slice(0, 5).map((job) => (
        <Link to={`/jobs/${job.id}`} state={navigationState(location, originLabel)} key={job.id}>
          <span>
            {job.name}
            <small>job_{job.id.slice(0, 8)}</small>
          </span>
          <StatusBadge status={job.status} />
          <span>—</span>
          <time>{formatDateTime(job.createdAt)}</time>
        </Link>
      ))}
    </div>
  );
}
function MiniWorkers({ rows, originLabel = "Workers" }: { rows: Worker[]; originLabel?: string }) {
  const location = useLocation();
  return (
    <div className="mini-table worker-mini">
      <div className="mini-head">
        <span>Worker</span>
        <span>Status</span>
        <span>CPU</span>
        <span>Memory</span>
      </div>
      {rows.slice(0, 5).map((worker) => (
        <Link to={`/workers/${worker.workerId}`} state={navigationState(location, originLabel)} key={worker.workerId}>
          <span>{worker.workerName}</span>
          <StatusBadge status={worker.status} />
          <span>
            {percent(
              used(worker.totalCpu, worker.availableCpu),
              worker.totalCpu,
            )}
            %
          </span>
          <span>
            {percent(
              used(worker.totalMemoryMb, worker.availableMemoryMb),
              worker.totalMemoryMb,
            )}
            %
          </span>
        </Link>
      ))}
    </div>
  );
}

type CapacityResource = {
  key: "cpu" | "memory" | "vram";
  label: string;
  total: number;
  runtimeUsed: number;
  workerAllocated: number;
  workerCount: number;
  unit: "vCPU" | "GiB";
  icon: ReactNode;
};

const compactNumber = (value: number) =>
  Number(value.toFixed(Number.isInteger(value) ? 0 : 1));

function ClusterCapacityCard({
  resources,
  stale,
}: {
  resources: CapacityResource[];
  stale: boolean;
}) {
  return (
    <section className="panel cluster-capacity-card">
      <h2>Cluster Capacity</h2>
      {stale && (
        <p className="warning">
          Live worker availability is stale; configured capacity remains authoritative.
        </p>
      )}
      <div className="cluster-capacity-details">
        {resources.map((resource) => {
          const idleWorkerCapacity = Math.max(0, resource.workerAllocated - resource.runtimeUsed);
          const representedCapacity = Math.max(resource.workerAllocated, resource.runtimeUsed);
          const remaining = Math.max(0, resource.total - representedCapacity);
          return (
            <article key={resource.key} className={`capacity-${resource.key}`}>
              <div className="capacity-resource-icon">{resource.icon}</div>
              <div className="capacity-resource-body">
                <header>
                  <h3>{resource.label}</h3>
                  <span>
                    <strong>{compactNumber(resource.runtimeUsed)} / {compactNumber(resource.total)} {resource.unit}</strong>
                    <small>{percent(resource.runtimeUsed, resource.total)}% used</small>
                  </span>
                </header>
                <div className="capacity-segmented-bar" aria-hidden="true">
                  <i
                    className="runtime"
                    style={{ width: `${percent(resource.runtimeUsed, resource.total)}%` }}
                  />
                  <i
                    className="workers"
                    style={{ width: `${percent(idleWorkerCapacity, resource.total)}%` }}
                  />
                  <i
                    className="remaining"
                    style={{ width: `${percent(remaining, resource.total)}%` }}
                  />
                </div>
                <div className="capacity-segment-legend">
                  <span className="runtime"><i />{compactNumber(resource.runtimeUsed)} {resource.unit} in use</span>
                  <span className="workers"><i />{compactNumber(idleWorkerCapacity)} {resource.unit} from {resource.workerCount} {resource.workerCount === 1 ? "worker" : "workers"}</span>
                  <span className="remaining"><i />{compactNumber(remaining)} {resource.unit} remaining</span>
                </div>
              </div>
            </article>
          );
        })}
      </div>
    </section>
  );
}

export function ClusterDetailPage() {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const location = useLocation();
  const { clusterId: id = "" } = useParams<{ clusterId: string }>();
  const [params, setParams] = useSearchParams();
  const tab = params.get("tab") ?? "overview";
  const cluster = useQuery({
    queryKey: qk.cluster(id),
    queryFn: () => topologyApi.cluster(id),
    retry: false,
  });
  const workers = useQuery({
    queryKey: ["cluster-workers", id],
    queryFn: () => topologyApi.clusterWorkers(id),
  });
  const jobs = useQuery({
    queryKey: ["cluster-jobs", id],
    queryFn: () => topologyApi.clusterJobs(id),
  });
  const configuration = useQuery({
    queryKey: qk.clusterConfiguration(id),
    queryFn: () => topologyApi.clusterConfiguration(id),
    enabled: tab === "overview" || tab === "configuration",
  });
  useEffect(() => {
    if (tab !== "jobs" || !cluster.data?.region) return;
    navigate(`/jobs?region=${encodeURIComponent(cluster.data.region)}`, {
      replace: true,
      state: navigationState(location, "Cluster"),
    });
  }, [cluster.data?.region, location, navigate, tab]);
  const operation = useMutation({
    mutationFn: (action: "drain" | "resume") =>
      action === "drain"
        ? administrationApi.drain(id)
        : administrationApi.resume(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: qk.cluster(id) });
      queryClient.invalidateQueries({ queryKey: qk.clusters });
    },
  });
  if (cluster.isLoading) return <Loading />;
  if (cluster.isError) return <ErrorState retry={() => cluster.refetch()} />;
  const c = cluster.data!,
    workerRows = workers.data ?? [],
    healthy = workerRows.filter((w) => ["READY", "DRAINED", "HEALTHY"].includes(w.status)).length,
    degraded = workerRows.filter((w) => ["STARTING", "DRAINING", "RESTART_QUEUED", "RESTARTING", "SUSPECT"].includes(w.status)).length,
    unhealthy = workerRows.filter((w) => w.status === "UNHEALTHY").length,
    unknown = Math.max(0, workerRows.length - healthy - degraded - unhealthy);
  const healthPercent = workerRows.length
    ? (healthy / workerRows.length) * 100
    : 0;
  const configuredCapacity = configuration.data?.capacity;
  const routingByWorker = new Map(
    configuration.data?.workers.map((worker) => [worker.workerId, worker.routingEnabled]) ?? [],
  );
  const enabledWorkerRows = workerRows.filter(
    (worker) => routingByWorker.get(worker.workerId) ?? worker.status !== "DRAINING",
  );
  const resourceCapacity = [
    {
      key: "cpu" as const,
      label: "CPU",
      total: configuredCapacity?.cpu ?? c.totalCpu ?? 0,
      allocated: enabledWorkerRows.reduce((sum, worker) => sum + (worker.totalCpu ?? 0), 0),
      runtime: workerRows.reduce((sum, worker) => sum + used(worker.totalCpu, worker.availableCpu), 0),
      unit: "vCPU" as const,
      icon: <Cpu size={30} />,
    },
    {
      key: "memory" as const,
      label: "Memory",
      total: (configuredCapacity?.memoryMb ?? c.totalMemoryMb ?? 0) / 1024,
      allocated: enabledWorkerRows.reduce((sum, worker) => sum + (worker.totalMemoryMb ?? 0), 0) / 1024,
      runtime: workerRows.reduce((sum, worker) => sum + used(worker.totalMemoryMb, worker.availableMemoryMb), 0) / 1024,
      unit: "GiB" as const,
      icon: <MemoryStick size={30} />,
    },
    {
      key: "vram" as const,
      label: "VRAM",
      total: (configuredCapacity?.vramMb ?? c.totalVramMb ?? 0) / 1024,
      allocated: enabledWorkerRows.reduce((sum, worker) => sum + (worker.totalVramMb ?? 0), 0) / 1024,
      runtime: workerRows.reduce((sum, worker) => sum + used(worker.totalVramMb, worker.availableVramMb), 0) / 1024,
      unit: "GiB" as const,
      icon: <CircuitBoard size={30} />,
    },
  ].map((resource) => {
    const workerAllocated = Math.min(resource.total, resource.allocated);
    return {
      key: resource.key,
      label: resource.label,
      total: resource.total,
      runtimeUsed: Math.min(resource.total, resource.runtime),
      workerAllocated,
      workerCount: enabledWorkerRows.length,
      unit: resource.unit,
      icon: resource.icon,
    } satisfies CapacityResource;
  });
  return (
    <main className="page cluster-detail-page">
      <ContextualBackLink fallbackTo="/clusters" fallbackLabel="Clusters" />
      <header className="page-title detail-title">
        <div>
          <span className="title-status">
            <h1>{c.name}</h1>
            <StatusBadge status={c.capacityStale ? "DEGRADED" : c.status} />
          </span>
          <p className="detail-meta-line">
            <span>
              <b>Region:</b>
              <RegionLabel region={c.region} />
            </span>
            <span>
              <b>Workers:</b>
              {c.workerCount}
            </span>
            <span>
              <b>Last report:</b>
              {age(c.lastCapacityReportAt)}
            </span>
          </p>
          <p>
            Region: {c.region} <b>•</b> Workers: {c.workerCount} <b>•</b> Last
            report {age(c.lastCapacityReportAt)}
          </p>
        </div>
        <div className="header-actions">
          <button
            type="button"
            disabled={operation.isPending}
            onClick={() => {
              const action = c.status === "DRAINING" ? "resume" : "drain";
              if (
                confirm(`${action === "drain" ? "Drain" : "Resume"} ${c.name}?`)
              )
                operation.mutate(action);
            }}
          >
            <RotateCw size={17} />
            {c.status === "DRAINING" ? "Resume Cluster" : "Drain Cluster"}
          </button>
          <button type="button" onClick={() => setParams({ tab: "workers" })}>
            <Network size={17} />
            View Workers
          </button>
          <button aria-label="More cluster actions">
            <Ellipsis size={19} />
          </button>
        </div>
      </header>
      {operation.data && (
        <p className="success-notice" role="status">
          {operation.data.safeResult}
        </p>
      )}
      {operation.isError && (
        <p className="form-error" role="alert">
          The cluster operation was not accepted.
        </p>
      )}
      <nav className="tabs" aria-label="Cluster detail tabs">
        {[
          ["overview", "Overview"],
          ["workers", "Workers"],
          ["queue", "Queue"],
          ["metrics", "Metrics"],
          ["configuration", "Configuration"],
        ].map(([key, label]) => (
          <button
            key={key}
            aria-current={tab === key ? "page" : undefined}
            onClick={() => setParams({ tab: key })}
          >
            {label}
          </button>
        ))}
      </nav>
      {tab === "overview" && (
        <div className="cluster-overview-grid">
          <ClusterCapacityCard resources={resourceCapacity} stale={c.capacityStale} />
          <section className="panel worker-health-card">
            <h2>Worker health</h2>
            <div className="health-layout">
              <dl>
                <div>
                  <dt>
                    <i className="healthy" />
                    Healthy
                  </dt>
                  <dd>
                    {healthy}
                    <small>
                      {workerRows.length
                        ? Math.round((healthy / workerRows.length) * 100)
                        : 0}
                      %
                    </small>
                  </dd>
                </div>
                <div>
                  <dt>
                    <i className="degraded" />
                    Degraded
                  </dt>
                  <dd>
                    {degraded}
                    <small>
                      {workerRows.length
                        ? Math.round((degraded / workerRows.length) * 100)
                        : 0}
                      %
                    </small>
                  </dd>
                </div>
                <div>
                  <dt>
                    <i className="unhealthy" />
                    Unhealthy
                  </dt>
                  <dd>
                    {unhealthy}
                    <small>
                      {workerRows.length
                        ? Math.round((unhealthy / workerRows.length) * 100)
                        : 0}
                      %
                    </small>
                  </dd>
                </div>
                <div>
                  <dt>
                    <i className="unknown" />
                    Unknown
                  </dt>
                  <dd>
                    {unknown}
                    <small>
                      {workerRows.length
                        ? Math.round((unknown / workerRows.length) * 100)
                        : 0}
                      %
                    </small>
                  </dd>
                </div>
              </dl>
              <div
                className="health-donut"
                role="img"
                aria-label={`${healthy} of ${workerRows.length} workers healthy`}
                style={{ "--healthy": `${healthPercent}%` } as CSSProperties}
              >
                <span>
                  <b>{workerRows.length}</b>
                  <small>Total</small>
                </span>
              </div>
            </div>
            <footer>
              <i />
              Cluster is operating normally
            </footer>
          </section>
          <section className="panel overview-list">
            <header>
              <h2>Recent jobs</h2>
              <button
                onClick={() =>
                  navigate(`/jobs?region=${encodeURIComponent(c.region)}`, {
                    state: navigationState(location, "Cluster"),
                  })
                }
              >
                View all jobs
                <ArrowRight size={15} />
              </button>
            </header>
            {jobs.isLoading ? (
              <Loading />
            ) : jobs.data?.items.length ? (
              <MiniJobs rows={jobs.data.items} originLabel="Cluster" />
            ) : (
              <Empty text="No owner-visible jobs were placed here." />
            )}
          </section>
          <section className="panel overview-list">
            <header>
              <h2>Workers</h2>
              <button onClick={() => setParams({ tab: "workers" })}>
                View all workers
                <ArrowRight size={15} />
              </button>
            </header>
            {workers.isLoading ? (
              <Loading />
            ) : workerRows.length ? (
              <MiniWorkers rows={workerRows} originLabel="Cluster" />
            ) : (
              <Empty text="No workers registered in this cluster." />
            )}
          </section>
        </div>
      )}
      {tab === "workers" &&
        (workers.isLoading ? (
          <Loading />
        ) : workerRows.length ? (
          <WorkerTable
            rows={workerRows}
            clusterNames={{ [c.clusterId]: c.name }}
            originLabel="Cluster"
          />
        ) : (
          <Empty text="No workers registered in this cluster." />
        ))}
      {tab === "queue" && <ClusterQueueTab cluster={c} />}
      {tab === "metrics" && <ClusterMetricsTab cluster={c} />}
      {tab === "configuration" && <ClusterConfigurationTab cluster={c} />}
    </main>
  );
}

function LegacyWorkerDetailPage() {
  const queryClient = useQueryClient();
  const location = useLocation();
  const { workerId: id = "" } = useParams<{ workerId: string }>();
  const query = useQuery({
    queryKey: qk.worker(id),
    queryFn: () => topologyApi.worker(id),
    retry: false,
  });
  const workerCluster = useQuery({
    queryKey: qk.cluster(query.data?.clusterId ?? ""),
    queryFn: () => topologyApi.cluster(query.data!.clusterId),
    enabled: !!query.data?.clusterId,
  });
  const restart = useMutation({
    mutationFn: () => administrationApi.restart(id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: qk.worker(id) }),
  });
  if (query.isLoading) return <Loading />;
  if (query.isError) return <ErrorState retry={() => query.refetch()} />;
  const w = query.data!;
  return (
    <main className="page worker-detail-page">
      <ContextualBackLink fallbackTo="/workers" fallbackLabel="Workers" />
      <header className="page-title detail-title">
        <div>
          <span className="title-status">
            <h1>{w.workerName}</h1>
            <StatusBadge status={w.status} />
          </span>
          <p className="detail-meta-line">
            <span>
              <b>Region:</b>
              <RegionLabel region={w.region} />
            </span>
            <span>
              <b>Heartbeat:</b>
              {age(w.receivedAt)}
            </span>
          </p>
          <p>
            {w.region} • heartbeat {age(w.receivedAt)}
          </p>
        </div>
        <div className="header-actions">
          <button
            type="button"
            disabled={w.busy || restart.isPending}
            title={w.busy ? "A busy worker cannot be restarted." : undefined}
            onClick={() => restart.mutate()}
          >
            <RotateCw size={17} />
            {restart.isPending ? "Restart requested…" : "Restart worker"}
          </button>
        </div>
      </header>
      {restart.data && (
        <p role="status" className="notice">
          {restart.data.safeResult}
        </p>
      )}
      {restart.isError && (
        <p role="alert" className="error-banner">
          Worker restart could not be requested.
        </p>
      )}
      <div className="detail-grid">
        <section className="panel">
          <h2>Resources</h2>
          <ProgressBar
            label="CPU used"
            value={used(w.totalCpu, w.availableCpu)}
            max={w.totalCpu}
          />
          <ProgressBar
            label="Memory used (MB)"
            value={used(w.totalMemoryMb, w.availableMemoryMb)}
            max={w.totalMemoryMb}
          />
        </section>
        <section className="panel">
          <h2>Session and workload</h2>
          <dl>
            <dt>Cluster</dt>
            <dd>
              <Link
                className="metadata-button compact"
                to={`/clusters/${w.clusterId}`}
                state={navigationState(location, "Worker")}
              >
                {workerCluster.data?.name ?? "View cluster"}
              </Link>
            </dd>
            <dt>Session</dt>
            <dd>
              <code>{w.workerSessionId ?? "Unavailable"}</code>
            </dd>
            <dt>Heartbeat sequence</dt>
            <dd>{w.heartbeatSequence ?? "Unavailable"}</dd>
            <dt>Observed</dt>
            <dd>{formatDateTime(w.observedAt, "Unavailable")}</dd>
            <dt>Workload</dt>
            <dd>{w.busy ? "Busy" : "Available"}</dd>
          </dl>
        </section>
        <section className="panel">
          <h2>Tags</h2>
          {Object.keys(w.tags).length ? (
            <dl>
              {Object.entries(w.tags).map(([key, value]) => (
                <div key={key}>
                  <dt>{key}</dt>
                  <dd>{value}</dd>
                </div>
              ))}
            </dl>
          ) : (
            <p>No tags reported.</p>
          )}
        </section>
      </div>
    </main>
  );
}

export { WorkerDetailPage } from "../features/workers/WorkerDetailPage";
