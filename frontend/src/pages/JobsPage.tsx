import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useLocation, useSearchParams } from "react-router-dom";
import { Box, CalendarDays, Ellipsis, Plus, Search } from "lucide-react";
import { jobsApi } from "../api/jobs";
import { topologyApi } from "../api/topology";
import type { Job } from "../api/contracts";
import { DataTable, type DataColumn } from "../components/data/DataTable";
import { FilterBar } from "../components/data/FilterBar";
import { Pagination } from "../components/data/Pagination";
import { StatusBadge } from "../components/ui/StatusBadge";
import { RegionLabel, regionFlag } from "../components/ui/RegionLabel";
import { formatDateTime, formatTime } from "../lib/format";
import { qk } from "../lib/queryKeys";
import { Empty, ErrorState, Loading } from "./States";
import {
  ContextualBackLink,
  navigationState,
} from "../components/navigation/ContextualBackLink";

const terminal = [
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
  "TIMED_OUT",
  "DEAD_LETTER",
];
const statuses = [
  "CREATED",
  "QUEUED",
  "ROUTED",
  "SCHEDULED",
  "STARTING",
  "RUNNING",
  "RETRYING",
  "CANCEL_REQUESTED",
  ...terminal,
];
const cancellable = new Set([
  "CREATED",
  "QUEUED",
  "ROUTED",
  "SCHEDULED",
  "STARTING",
  "RUNNING",
  "RETRYING",
]);

function duration(job: Job) {
  const start = new Date(
    job.startedAt ?? job.queuedAt ?? job.createdAt,
  ).getTime();
  const end = job.finishedAt
    ? new Date(job.finishedAt).getTime()
    : ["RUNNING", "STARTING"].includes(job.status)
      ? Date.now()
      : start;
  const seconds = Math.max(0, Math.round((end - start) / 1000));
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  return `${minutes}m ${seconds % 60}s`;
}

function JobActions({
  job,
  cancelling,
  onCancel,
  originLabel,
}: {
  job: Job;
  cancelling: boolean;
  onCancel: () => void;
  originLabel: string;
}) {
  const location = useLocation();
  const [open, setOpen] = useState(false);
  const [position, setPosition] = useState({ left: 0, top: 0 });
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);

  function placeMenu() {
    const trigger = triggerRef.current;
    if (!trigger) return;
    const rect = trigger.getBoundingClientRect();
    const width = 150;
    const height = cancellable.has(job.status) ? 132 : 92;
    const left = Math.max(
      12,
      Math.min(rect.right - width, window.innerWidth - width - 12),
    );
    const top =
      rect.bottom + height + 8 > window.innerHeight
        ? rect.top - height - 8
        : rect.bottom + 8;
    setPosition({ left, top: Math.max(12, top) });
  }

  useEffect(() => {
    if (!open) return;
    placeMenu();
    const close = (event: MouseEvent) => {
      const target = event.target as Node;
      if (
        !triggerRef.current?.contains(target) &&
        !menuRef.current?.contains(target)
      )
        setOpen(false);
    };
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        setOpen(false);
        triggerRef.current?.focus();
      }
    };
    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", closeOnEscape);
    window.addEventListener("resize", placeMenu);
    window.addEventListener("scroll", placeMenu, true);
    return () => {
      document.removeEventListener("mousedown", close);
      document.removeEventListener("keydown", closeOnEscape);
      window.removeEventListener("resize", placeMenu);
      window.removeEventListener("scroll", placeMenu, true);
    };
  }, [open, job.status]);

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        className="row-action-trigger"
        aria-label={`Actions for ${job.name}`}
        aria-expanded={open}
        aria-haspopup="menu"
        onClick={() => {
          placeMenu();
          setOpen((value) => !value);
        }}
      >
        <Ellipsis size={19} />
      </button>
      {open &&
        createPortal(
          <div
            ref={menuRef}
            className="row-actions-portal"
            role="menu"
            style={position}
          >
            <Link
              role="menuitem"
              to={`/jobs/${job.id}`}
              state={navigationState(location, originLabel)}
              onClick={() => setOpen(false)}
            >
              View
            </Link>
            <Link
              role="menuitem"
              to={`/create?clone=${job.id}`}
              onClick={() => setOpen(false)}
            >
              Clone
            </Link>
            {cancellable.has(job.status) && (
              <button
                role="menuitem"
                disabled={cancelling}
                onClick={() => {
                  setOpen(false);
                  onCancel();
                }}
              >
                Cancel
              </button>
            )}
          </div>,
          document.body,
        )}
    </>
  );
}

export function JobsPage({ history = false }: { history?: boolean }) {
  const location = useLocation();
  const [params, setParams] = useSearchParams();
  const queryClient = useQueryClient();
  const [searchText, setSearchText] = useState(params.get("q") ?? "");
  const [selectedJobs, setSelectedJobs] = useState<Set<string>>(new Set());
  const selectedStatuses = params.getAll("status").length
    ? params.getAll("status")
    : history
      ? terminal
      : [];

  useEffect(() => setSearchText(params.get("q") ?? ""), [params]);
  useEffect(() => {
    const timeout = window.setTimeout(() => {
      const current = params.get("q") ?? "";
      if (searchText.trim() === current) return;
      const next = new URLSearchParams(params);
      searchText.trim() ? next.set("q", searchText.trim()) : next.delete("q");
      next.set("page", "0");
      setParams(next, { replace: true });
    }, 350);
    return () => window.clearTimeout(timeout);
  }, [searchText, params, setParams]);

  const request = new URLSearchParams(params);
  if (history && !request.has("status"))
    terminal.forEach((status) => request.append("status", status));
  const from = request.get("from"),
    to = request.get("to");
  request.delete("from");
  request.delete("to");
  if (from) request.set("createdFrom", `${from}T00:00:00.000Z`);
  if (to) request.set("createdTo", `${to}T23:59:59.999Z`);
  if (!request.has("size")) request.set("size", "25");
  if (!request.has("sort")) request.set("sort", "createdAt,desc");
  const search = `?${request.toString()}`;
  const jobs = useQuery({
    queryKey: qk.jobs(search),
    queryFn: () => jobsApi.list(search),
  });
  const clusters = useQuery({
    queryKey: ["clusters"],
    queryFn: topologyApi.clusters,
  });
  const cancel = useMutation({
    mutationFn: (id: string) => jobsApi.cancel(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ["jobs"] });
      queryClient.invalidateQueries({ queryKey: ["dashboard-summary"] });
    },
  });

  function change(key: string, value: string) {
    const next = new URLSearchParams(params);
    value ? next.set(key, value) : next.delete(key);
    next.set("page", "0");
    setParams(next);
  }
  function toggleStatus(status: string) {
    const next = new URLSearchParams(params);
    const values = selectedStatuses.includes(status)
      ? selectedStatuses.filter((item) => item !== status)
      : [...selectedStatuses, status];
    next.delete("status");
    values.forEach((item) => next.append("status", item));
    next.set("page", "0");
    setParams(next);
  }
  function selectJob(id: string, checked: boolean) {
    setSelectedJobs((current) => {
      const next = new Set(current);
      checked ? next.add(id) : next.delete(id);
      return next;
    });
  }

  if (jobs.isLoading) return <Loading />;
  if (jobs.isError) return <ErrorState retry={() => jobs.refetch()} />;
  const data = jobs.data!;
  const allSelected =
    data.items.length > 0 &&
    data.items.every((job) => selectedJobs.has(job.id));
  const columns: DataColumn<Job>[] = [
    {
      key: "select",
      header: (
        <input
          className="row-check"
          type="checkbox"
          aria-label="Select all jobs"
          checked={allSelected}
          onChange={(event) =>
            setSelectedJobs(
              event.target.checked
                ? new Set(data.items.map((job) => job.id))
                : new Set(),
            )
          }
        />
      ),
      cell: (job) => (
        <input
          className="row-check"
          type="checkbox"
          aria-label={`Select ${job.name}`}
          checked={selectedJobs.has(job.id)}
          onChange={(event) => selectJob(job.id, event.target.checked)}
        />
      ),
    },
    {
      key: "name",
      header: "Name",
      cell: (job) => (
        <span className="job-identity">
          <i className="row-entity-icon">
            <Box size={18} />
          </i>
          <span>
            <Link
              to={`/jobs/${job.id}`}
              state={navigationState(location, history ? "History" : "Jobs")}
            >
              {job.name}
            </Link>
            <code>job_{job.id.slice(0, 8)}</code>
          </span>
        </span>
      ),
    },
    {
      key: "status",
      header: "Status",
      cell: (job) => <StatusBadge status={job.status} />,
    },
    {
      key: "region",
      header: "Region",
      cell: (job) => (
        <span>
          <RegionLabel region={job.actualRegion ?? job.preferredRegion} />
          {job.clusterName && <small>{job.clusterName}</small>}
        </span>
      ),
    },
    { key: "priority", header: "Priority", cell: (job) => job.priority },
    {
      key: "created",
      header: "Created",
      cell: (job) => (
        <time dateTime={job.createdAt}>
          {formatDateTime(job.createdAt)}
          <small>
            {job.queuedAt ? `Queued ${formatTime(job.queuedAt)}` : "Not queued"}
          </small>
        </time>
      ),
    },
    { key: "duration", header: "Duration", cell: duration },
    {
      key: "actions",
      header: <span className="sr-only">Actions</span>,
      cell: (job) => (
        <JobActions
          job={job}
          cancelling={cancel.isPending}
          originLabel={history ? "History" : "Jobs"}
          onCancel={() => {
            if (confirm(`Cancel ${job.name}?`)) cancel.mutate(job.id);
          }}
        />
      ),
    },
  ];

  return (
    <main className="page jobs-page">
      <ContextualBackLink
        fallbackTo="/jobs"
        fallbackLabel="Jobs"
        contextualOnly
      />
      <header className="page-title">
        <div>
          <h1>{history ? "History" : "Jobs"}</h1>
          <p>
            {history
              ? "Review completed and terminal job runs"
              : "Search, filter, and monitor distributed jobs"}
          </p>
        </div>
        <Link className="button" to="/create">
          <Plus size={18} />
          New Job
        </Link>
      </header>
      <FilterBar onSubmit={(event) => event.preventDefault()}>
        <label className="search-field">
          <span className="sr-only">Search</span>
          <Search size={18} />
          <input
            aria-label="Search jobs"
            value={searchText}
            onChange={(event) => setSearchText(event.target.value)}
            placeholder="Search jobs…"
          />
        </label>
        <details className="filter-menu">
          <summary>
            Status
            {selectedStatuses.length ? ` (${selectedStatuses.length})` : ""}
          </summary>
          <div>
            {statuses.map((status) => (
              <label key={status}>
                <input
                  type="checkbox"
                  checked={selectedStatuses.includes(status)}
                  onChange={() => toggleStatus(status)}
                />
                {status.replaceAll("_", " ")}
              </label>
            ))}
          </div>
        </details>
        <label>
          <span className="sr-only">Region</span>
          <select
            aria-label="Region"
            value={params.get("region") ?? ""}
            onChange={(event) => change("region", event.target.value)}
          >
            <option value="">Region</option>
            {clusters.data?.map((cluster) => (
              <option key={cluster.region} value={cluster.region}>
                {regionFlag(cluster.region)} {cluster.region}
              </option>
            ))}
          </select>
        </label>
        <label>
          <span className="sr-only">Priority</span>
          <select
            aria-label="Priority"
            value={params.get("priority") ?? ""}
            onChange={(event) => change("priority", event.target.value)}
          >
            <option value="">Priority</option>
            {Array.from({ length: 11 }, (_, priority) => (
              <option key={priority}>{priority}</option>
            ))}
          </select>
        </label>
        <div className="date-range">
          <CalendarDays size={18} />
          <label>
            <span className="sr-only">Created from</span>
            <input
              aria-label="Created from"
              type="date"
              value={params.get("from") ?? ""}
              onChange={(event) => change("from", event.target.value)}
            />
          </label>
          <span>–</span>
          <label>
            <span className="sr-only">Created to</span>
            <input
              aria-label="Created to"
              type="date"
              value={params.get("to") ?? ""}
              onChange={(event) => change("to", event.target.value)}
            />
          </label>
        </div>
        <button
          className="clear-filters"
          type="button"
          onClick={() => {
            setSearchText("");
            setParams(new URLSearchParams());
          }}
        >
          Clear filters
        </button>
      </FilterBar>
      {cancel.isError && (
        <p className="form-error" role="alert">
          The job could not be cancelled. Refresh and try again.
        </p>
      )}
      {!data.items.length ? (
        <Empty text="No jobs match these filters." />
      ) : (
        <DataTable
          rows={data.items}
          columns={columns}
          rowKey={(job) => job.id}
          caption={history ? "Terminal job history" : "Jobs"}
        />
      )}
      <div className="table-footer">
        <span>
          Showing {data.items.length ? data.page * data.size + 1 : 0} to{" "}
          {Math.min((data.page + 1) * data.size, data.totalItems)} of{" "}
          {data.totalItems} jobs
        </span>
        {selectedJobs.size > 0 && <small>{selectedJobs.size} selected</small>}
        <Pagination
          page={data.page}
          totalPages={data.totalPages}
          onChange={(page) => {
            const next = new URLSearchParams(params);
            next.set("page", String(page));
            setParams(next);
          }}
        />
      </div>
    </main>
  );
}

export const HistoryPage = () => <JobsPage history />;
