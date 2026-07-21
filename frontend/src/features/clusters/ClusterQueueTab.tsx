import { useEffect, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Heart, Info, ListFilter, RefreshCw, Search } from "lucide-react";
import { useLocation, useNavigate } from "react-router-dom";
import type { Cluster, ClusterQueueItem } from "../../api/contracts";
import { topologyApi } from "../../api/topology";
import { Pagination } from "../../components/data/Pagination";
import { formatDateTime } from "../../lib/format";
import { ErrorState, Loading } from "../../pages/States";
import { navigationState } from "../../components/navigation/ContextualBackLink";

function duration(seconds: number) {
  if (seconds < 60) return `${Math.round(seconds)}s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m`;
  return `${Math.floor(minutes / 60)}h ${minutes % 60}m`;
}

function priority(item: ClusterQueueItem) {
  if (item.priority >= 10) return { label: "High", tone: "high" };
  if (item.priority >= 5) return { label: "Medium", tone: "medium" };
  return { label: "Low", tone: "low" };
}

export function ClusterQueueTab({ cluster }: { cluster: Cluster }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [search, setSearch] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");
  const [priorityFilter, setPriorityFilter] = useState("all");
  const [resourceFilter, setResourceFilter] = useState("all");
  const [jobType, setJobType] = useState("all");
  const [sort, setSort] = useState("oldest");
  const [page, setPage] = useState(0);
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedSearch(search.trim());
      setPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [search]);
  const queue = useQuery({
    queryKey: [
      "cluster-queue",
      cluster.clusterId,
      debouncedSearch,
      priorityFilter,
      resourceFilter,
      jobType,
      sort,
      page,
    ],
    queryFn: () =>
      topologyApi.clusterQueue(cluster.clusterId, {
        q: debouncedSearch,
        priority: priorityFilter,
        resources: resourceFilter,
        jobType,
        sort,
        page,
        size: 10,
      }),
    refetchInterval: 10_000,
  });
  const depth = queue.data?.totalItems ?? cluster.queueDepth;
  const queueHealth =
    !cluster.capacityStale && cluster.status === "HEALTHY"
      ? "Healthy"
      : cluster.status === "DRAINING"
        ? "Draining"
        : "Degraded";
  const setFilter = (setter: (value: string) => void, value: string) => {
    setter(value);
    setPage(0);
  };

  return (
    <section className="cluster-queue-tab" aria-labelledby="cluster-queue-heading">
      <h2 id="cluster-queue-heading" className="sr-only">
        Cluster queue
      </h2>
      <div className="queue-summary-grid">
        <article className="queue-summary-card">
          <i><ListFilter size={27} /></i>
          <span>
            <small>Queue depth</small>
            <b>{depth}</b>
            <span>jobs waiting</span>
          </span>
        </article>
        <article className="queue-summary-card">
          <i><Heart size={28} /></i>
          <span>
            <small>Queue health</small>
            <b className={`queue-health ${queueHealth.toLowerCase()}`}>{queueHealth}</b>
          </span>
        </article>
      </div>
      <div className="queue-toolbar" aria-label="Queue filters">
        <label className="queue-search">
          <Search size={18} />
          <span className="sr-only">Search queue</span>
          <input
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            placeholder="Search by job name or ID..."
          />
        </label>
        <label>
          <span>Priority</span>
          <select
            aria-label="Priority"
            value={priorityFilter}
            onChange={(event) => setFilter(setPriorityFilter, event.target.value)}
          >
            <option value="all">All</option>
            <option value="high">High</option>
            <option value="medium">Medium</option>
            <option value="low">Low</option>
          </select>
        </label>
        <label>
          <span>Resources</span>
          <select
            aria-label="Resources"
            value={resourceFilter}
            onChange={(event) => setFilter(setResourceFilter, event.target.value)}
          >
            <option value="all">All</option>
            <option value="small">Up to 2 vCPU</option>
            <option value="medium">3–4 vCPU</option>
            <option value="large">5+ vCPU</option>
          </select>
        </label>
        <label>
          <span>Job Type</span>
          <select
            aria-label="Job Type"
            value={jobType}
            onChange={(event) => setFilter(setJobType, event.target.value)}
          >
            <option value="all">All</option>
            <option value="general">General</option>
            <option value="batch">Batch</option>
            <option value="training">Training</option>
            <option value="data">Data</option>
          </select>
        </label>
        <label className="queue-sort">
          <span>Sort by</span>
          <select
            aria-label="Sort queue"
            value={sort}
            onChange={(event) => setFilter(setSort, event.target.value)}
          >
            <option value="oldest">Queued (Oldest)</option>
            <option value="newest">Queued (Newest)</option>
            <option value="priority">Priority</option>
          </select>
        </label>
        <button
          className="queue-refresh"
          aria-label="Refresh queue"
          title="Refresh queue"
          onClick={() => queue.refetch()}
          disabled={queue.isFetching}
        >
          <RefreshCw size={19} className={queue.isFetching ? "spin" : undefined} />
        </button>
      </div>
      {queue.isLoading ? (
        <Loading />
      ) : queue.isError ? (
        <ErrorState retry={() => queue.refetch()} />
      ) : (
        <div className="queue-table-card">
          <div className="table-wrap" tabIndex={0} role="region" aria-label="Cluster queue table">
            <table className="queue-table">
              <thead>
                <tr>
                  <th>Position</th>
                  <th>Job Name</th>
                  <th>Job ID</th>
                  <th>Priority</th>
                  <th>Queued Since</th>
                  <th>Wait Time</th>
                  <th>Resources</th>
                </tr>
              </thead>
              <tbody>
                {queue.data?.items.map((item, index) => {
                  const itemPriority = priority(item);
                  return (
                    <tr
                      className="clickable-row"
                      tabIndex={0}
                      key={item.id}
                      onClick={() => navigate(`/jobs/${item.id}`, { state: navigationState(location, "Cluster") })}
                      onKeyDown={(event) => {
                        if (event.key === "Enter" || event.key === " ") navigate(`/jobs/${item.id}`, { state: navigationState(location, "Cluster") });
                      }}
                    >
                      <td><b>{(queue.data?.page ?? 0) * (queue.data?.size ?? 10) + index + 1}</b></td>
                      <td><b>{item.name}</b><small>{item.jobType || "Waiting for placement"}</small></td>
                      <td><code>{item.id.slice(0, 8)}</code></td>
                      <td><span className={`queue-priority ${itemPriority.tone}`}>{itemPriority.label}</span></td>
                      <td><time>{formatDateTime(item.queuedAt, "Waiting")}</time></td>
                      <td>{duration(item.waitSeconds)}</td>
                      <td>{item.requestedCpu} vCPU <b>•</b> {item.requestedMemoryMb >= 1024 ? `${(item.requestedMemoryMb / 1024).toFixed(item.requestedMemoryMb % 1024 ? 1 : 0)} GB` : `${item.requestedMemoryMb} MB`}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          {!queue.data?.items.length && (
            <p className="queue-empty">No jobs match the current queue filters.</p>
          )}
          <footer className="queue-table-footer">
            <span>
              Showing {queue.data?.items.length ?? 0} of {queue.data?.totalItems ?? 0} queued jobs
            </span>
            <Pagination
              page={queue.data?.page ?? 0}
              totalPages={queue.data?.totalPages ?? 0}
              onChange={setPage}
            />
          </footer>
        </div>
      )}
      <p className="queue-help"><Info size={18} />Queue view shows jobs that are awaiting placement on this cluster.</p>
    </section>
  );
}
