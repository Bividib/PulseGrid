import {
  Activity,
  ArrowLeft,
  ArrowRight,
  Bell,
  BellRing,
  Box,
  CalendarDays,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  CircleStop,
  Clock3,
  Code2,
  Copy,
  Cpu,
  Database,
  Ellipsis,
  ExternalLink,
  Eye,
  FileText,
  Filter,
  Gauge,
  HardDrive,
  History,
  Image,
  KeyRound,
  Layers3,
  Menu,
  Plus,
  RefreshCw,
  Rocket,
  Save,
  Search,
  Server,
  Settings,
  SlidersHorizontal,
  Terminal,
  Users,
  Workflow,
  X,
} from "lucide-react";
import { ChangeEvent, FormEvent, Fragment, ReactNode, useEffect, useMemo, useState } from "react";
import { QueryClient, QueryClientProvider, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import "./App.css";
import { AuthPage, LandingPage, publicRouteFromHash } from "./PublicPages";
import {
  ApiCluster,
  ApiError,
  ApiJobAttempt,
  ApiJobDetail,
  ApiJobEvent,
  ApiJobSummary,
  ApiWorker,
  cancelJob,
  getJob,
  listClusters,
  listJobAttempts,
  listJobEvents,
  listJobs,
  listWorkers,
  submitJob,
  tailAttemptLog,
} from "./api";

const queryClient = new QueryClient();

type View =
  | "jobs"
  | "job-detail"
  | "create"
  | "clusters"
  | "cluster-detail"
  | "workers"
  | "history"
  | "settings";

type JobStatus = string;

type Job = {
  id: string;
  name: string;
  image: string;
  command: string;
  status: JobStatus;
  region: string;
  priority: number;
  created: string;
  duration: string;
  type: "terminal" | "box" | "code" | "database" | "image" | "rocket" | "activity";
};

type Worker = {
  id: string;
  name: string;
  cluster: string;
  status: string;
  cpu: number;
  memory: number;
  runningJobs: number;
  heartbeat: string;
};

type Cluster = {
  id: string;
  name: string;
  region: string;
  status: string;
  workers: number;
  cpu: string;
  cpuFree: number;
  memory: string;
  memoryFree: number;
  jobs: number;
  report: string;
};

const demoJobs: Job[] = [
  { id: "job_8f3a1c2d", name: "Example sleep job", image: "python:3.10-slim", command: "python sleep.py --duration 60", status: "Running", region: "eu-west-1", priority: 0, created: "May 22, 2025 10:24:31 AM", duration: "1m 12s", type: "terminal" },
  { id: "job_7b9e2f11", name: "Data aggregation", image: "python:3.11", command: "python aggregate.py", status: "Queued", region: "us-east-1", priority: 1, created: "May 22, 2025 10:24:33 AM", duration: "—", type: "box" },
  { id: "job_6a7d3e90", name: "Model training", image: "python:3.11", command: "python train.py", status: "Running", region: "us-east-1", priority: 0, created: "May 22, 2025 10:12:45 AM", duration: "8m 45s", type: "code" },
  { id: "job_1e5f7a33", name: "Report generation", image: "python:3.11", command: "python report.py", status: "Succeeded", region: "eu-central-1", priority: 2, created: "May 22, 2025 10:05:20 AM", duration: "2m 31s", type: "database" },
  { id: "job_2d4b6c77", name: "Image processing", image: "python:3.11", command: "python process.py", status: "Failed", region: "ap-southeast-1", priority: 0, created: "May 22, 2025 09:58:18 AM", duration: "1m 02s", type: "image" },
  { id: "job_3c8f9a21", name: "Dataset export", image: "python:3.11", command: "python export.py", status: "Cancelled", region: "eu-west-1", priority: 1, created: "May 22, 2025 09:51:09 AM", duration: "40s", type: "database" },
  { id: "job_9a2b4c55", name: "Cleanup temporary files", image: "alpine:latest", command: "sh cleanup.sh", status: "Succeeded", region: "eu-west-1", priority: 1, created: "May 22, 2025 09:45:12 AM", duration: "15s", type: "rocket" },
  { id: "job_5d6f8e99", name: "Sync metadata", image: "python:3.11", command: "python sync.py", status: "Running", region: "eu-central-1", priority: 0, created: "May 22, 2025 09:40:01 AM", duration: "6m 11s", type: "activity" },
];

const demoWorkers: Worker[] = [
  { id: "wrk_a1b2c3d4", name: "worker-07", cluster: "eu-central-1", status: "Healthy", cpu: 62, memory: 58, runningJobs: 2, heartbeat: "12s ago" },
  { id: "wrk_b2c3d4e5", name: "worker-02", cluster: "us-east-1", status: "Healthy", cpu: 48, memory: 45, runningJobs: 1, heartbeat: "15s ago" },
  { id: "wrk_c3d4e5f6", name: "worker-03", cluster: "eu-west-1", status: "Degraded", cpu: 76, memory: 71, runningJobs: 3, heartbeat: "24s ago" },
  { id: "wrk_d4e5f6g7", name: "worker-08", cluster: "us-west-2", status: "Healthy", cpu: 35, memory: 32, runningJobs: 0, heartbeat: "26s ago" },
  { id: "wrk_e5f6g7h8", name: "worker-11", cluster: "ap-southeast-1", status: "Healthy", cpu: 41, memory: 39, runningJobs: 1, heartbeat: "28s ago" },
  { id: "wrk_f6g7h8i9", name: "worker-05", cluster: "eu-central-1", status: "Offline", cpu: 0, memory: 0, runningJobs: 0, heartbeat: "3m 41s ago" },
  { id: "wrk_g7h8i9j0", name: "worker-09", cluster: "eu-west-1", status: "Degraded", cpu: 68, memory: 62, runningJobs: 2, heartbeat: "4m 12s ago" },
  { id: "wrk_h8i9j0k1", name: "worker-01", cluster: "us-east-1", status: "Healthy", cpu: 22, memory: 27, runningJobs: 0, heartbeat: "4m 31s ago" },
];

const demoClusters: Cluster[] = [
  { id: "demo-eu-west", name: "eu-west-1", region: "eu", status: "Healthy", workers: 32, cpu: "216 vCPU", cpuFree: 72, memory: "512 GiB", memoryFree: 68, jobs: 18, report: "May 22, 2025 10:24:31 AM" },
  { id: "demo-eu-central", name: "eu-central-1", region: "eu", status: "Degraded", workers: 24, cpu: "128 vCPU", cpuFree: 38, memory: "256 GiB", memoryFree: 41, jobs: 9, report: "May 22, 2025 10:05:20 AM" },
  { id: "demo-us-east", name: "us-east-1", region: "am", status: "Healthy", workers: 48, cpu: "384 vCPU", cpuFree: 65, memory: "768 GiB", memoryFree: 61, jobs: 21, report: "May 22, 2025 10:24:30 AM" },
  { id: "demo-ap-southeast", name: "ap-southeast-1", region: "ap", status: "Offline", workers: 0, cpu: "0 vCPU", cpuFree: 0, memory: "0 GiB", memoryFree: 0, jobs: 0, report: "May 22, 2025 09:51:09 AM" },
];

const viewFromHash = (): View => {
  const path = window.location.hash.replace("#/", "");
  const value = path.startsWith("jobs/") ? "job-detail" : path.startsWith("clusters/") ? "cluster-detail" : path as View;
  return ["jobs", "job-detail", "create", "clusters", "cluster-detail", "workers", "history", "settings"].includes(value)
    ? value
    : "jobs";
};

const selectedJobIdFromHash = () => {
  const match = window.location.hash.match(/^#\/jobs\/([^/]+)$/);
  return match?.[1] ?? null;
};

const selectedClusterIdFromHash = () => {
  const match = window.location.hash.match(/^#\/clusters\/([^/]+)$/);
  return match?.[1] ?? null;
};

function navigate(view: View, id?: string) {
  if (view === "job-detail" && id) {
    window.location.hash = `/jobs/${id}`;
    return;
  }
  if (view === "cluster-detail" && id) {
    window.location.hash = `/clusters/${id}`;
    return;
  }
  window.location.hash = `/${view}`;
}

function fetchJobs(): Promise<Job[]> {
  return listJobs()
    .then((rows) => rows.map(mapJobSummary));
}

function fetchClusters(): Promise<Cluster[]> {
  return Promise.all([listClusters(), listWorkers(), listJobs()])
    .then(([clusterRows, workerRows, jobRows]) => clusterRows.map((cluster) => mapCluster(cluster, workerRows, jobRows)));
}

function fetchWorkers(): Promise<Worker[]> {
  return Promise.all([listWorkers(), listJobAttemptsForWorkerCounts()])
    .then(([rows, runningCounts]) => rows.map((worker) => mapWorker(worker, runningCounts.get(worker.workerId) ?? 0)));
}

async function listJobAttemptsForWorkerCounts() {
  const jobs = await listJobs();
  const attempts = await Promise.all(jobs.map((job) => listJobAttempts(job.id).catch(() => [])));
  const counts = new Map<string, number>();
  attempts.flat().forEach((attempt) => {
    if (attempt.workerId && ["ASSIGNED", "STARTING", "RUNNING"].includes(attempt.status)) {
      counts.set(attempt.workerId, (counts.get(attempt.workerId) ?? 0) + 1);
    }
  });
  return counts;
}

function titleCaseStatus(status: string) {
  return status.toLowerCase().replace(/(^|_)(\w)/g, (_, __, letter) => letter.toUpperCase()).replace("Dead Letter", "Dead Letter");
}

function mapJobSummary(row: ApiJobSummary, index: number): Job {
  const fallback = demoJobs[index % demoJobs.length];
  return {
    ...fallback,
    id: row.id,
    name: row.name,
    image: row.image,
    command: row.command,
    status: titleCaseStatus(row.status),
    region: row.preferredRegion || row.regionMode || "any",
    priority: row.priority ?? 0,
    created: formatDate(row.queuedAt ?? row.queued_at),
    duration: durationLabel(row.startedAt ?? row.started_at, row.finishedAt ?? row.finished_at, row.status),
  };
}

function mapWorker(row: ApiWorker, runningJobs: number): Worker {
  return {
    id: row.workerId,
    name: row.workerName,
    cluster: row.region,
    status: workerStatusLabel(row),
    cpu: utilization(row.totalCpu, row.availableCpu),
    memory: utilization(row.totalMemoryMb, row.availableMemoryMb),
    runningJobs,
    heartbeat: relativeTime(row.receivedAt ?? row.observedAt),
  };
}

function workerStatusLabel(row: ApiWorker) {
  if (row.stale || row.status === "OFFLINE") {
    return "Offline";
  }
  return titleCaseStatus(row.status);
}

function workerStatusNeedsAttention(status: string) {
  return !["Healthy", "Registered", "Offline"].includes(status);
}

function mapCluster(cluster: ApiCluster, workerRows: ApiWorker[], jobRows: ApiJobSummary[]): Cluster {
  const clusterWorkers = workerRows.filter((worker) => worker.clusterId === cluster.clusterId);
  const activeJobs = jobRows.filter((job) => (job.preferredRegion || "") === cluster.region && ["ROUTED", "SCHEDULED", "STARTING", "RUNNING"].includes(job.status)).length;
  const totalCpu = cluster.totalCpu ?? clusterWorkers.reduce((sum, worker) => sum + worker.totalCpu, 0);
  const freeCpu = clusterWorkers.reduce((sum, worker) => sum + worker.availableCpu, 0);
  const totalMemory = cluster.totalMemoryMb ?? clusterWorkers.reduce((sum, worker) => sum + worker.totalMemoryMb, 0);
  const freeMemory = clusterWorkers.reduce((sum, worker) => sum + worker.availableMemoryMb, 0);
  return {
    id: cluster.clusterId,
    name: cluster.name,
    region: cluster.region,
    status: titleCaseStatus(cluster.status),
    workers: clusterWorkers.length,
    cpu: `${totalCpu} vCPU`,
    cpuFree: totalCpu > 0 ? Math.round((freeCpu / totalCpu) * 100) : 0,
    memory: `${Math.round(totalMemory / 1024)} GiB`,
    memoryFree: totalMemory > 0 ? Math.round((freeMemory / totalMemory) * 100) : 0,
    jobs: activeJobs,
    report: formatDate(cluster.lastCapacityReportAt),
  };
}

function utilization(total: number, available: number) {
  if (total <= 0) return 0;
  return Math.max(0, Math.min(100, Math.round(((total - available) / total) * 100)));
}

function formatDate(value?: string | null) {
  if (!value) return "-";
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "medium" }).format(new Date(value));
}

function relativeTime(value?: string | null) {
  if (!value) return "not seen";
  const seconds = Math.max(0, Math.round((Date.now() - new Date(value).getTime()) / 1000));
  if (seconds < 60) return `${seconds}s ago`;
  const minutes = Math.round(seconds / 60);
  return minutes < 60 ? `${minutes}m ago` : `${Math.round(minutes / 60)}h ago`;
}

function durationLabel(start?: string | null, end?: string | null, status?: string) {
  if (!start) return status === "QUEUED" || status === "CREATED" ? "Pending" : "-";
  const stop = end ? new Date(end).getTime() : Date.now();
  const seconds = Math.max(0, Math.round((stop - new Date(start).getTime()) / 1000));
  if (seconds < 60) return `${seconds}s`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)}m ${seconds % 60}s`;
  return `${Math.floor(seconds / 3600)}h ${Math.floor((seconds % 3600) / 60)}m`;
}

function StatusBadge({ status }: { status: string }) {
  const normalized = status.toLowerCase();
  return (
    <span className={`status-badge status-${normalized}`}>
      <span className="status-dot" />
      {status}
    </span>
  );
}

function Region({ name }: { name: string }) {
  const flag = name.startsWith("us") ? "🇺🇸" : name.startsWith("ap") ? "🇸🇬" : "🇪🇺";
  return <span className="region-label"><span>{flag}</span>{name}</span>;
}

function ProgressBar({ value, warning = false }: { value: number; warning?: boolean }) {
  return (
    <div className="progress-track" aria-label={`${value}%`}>
      <span className={warning ? "progress-fill warning" : "progress-fill"} style={{ width: `${value}%` }} />
    </div>
  );
}

function JobTypeIcon({ type }: { type: Job["type"] }) {
  const icons = {
    terminal: Terminal,
    box: Box,
    code: Code2,
    database: Database,
    image: Image,
    rocket: Rocket,
    activity: Activity,
  };
  const Icon = icons[type];
  return <Icon size={19} />;
}

function IconButton({ children, label, onClick }: { children: ReactNode; label: string; onClick?: () => void }) {
  return <button className="icon-button" type="button" aria-label={label} title={label} onClick={onClick}>{children}</button>;
}

function FilterControl({ children, wide = false }: { children: ReactNode; wide?: boolean }) {
  return <button type="button" className={`filter-control${wide ? " filter-wide" : ""}`}>{children}<ChevronDown size={15} /></button>;
}

function SearchField({ placeholder }: { placeholder: string }) {
  return <label className="search-field"><Search size={18} /><input aria-label={placeholder} placeholder={placeholder} /></label>;
}

function EmptyCheckbox() {
  return <span className="checkbox" aria-hidden="true" />;
}

function TableFooter({ text }: { text: string }) {
  return (
    <div className="table-footer">
      <span>{text}</span>
      <div className="pagination">
        <IconButton label="Previous page"><ChevronLeft size={16} /></IconButton>
        <button className="page-number active">1</button>
        <button className="page-number">2</button>
        <button className="page-number">3</button>
        <span>…</span>
        <button className="page-number">6</button>
        <IconButton label="Next page"><ChevronRight size={16} /></IconButton>
      </div>
    </div>
  );
}

function Sidebar({ view, open, close }: { view: View; open: boolean; close: () => void }) {
  const nav = [
    { view: "jobs" as View, label: "Jobs", icon: Server },
    { view: "create" as View, label: "Create Job", icon: Plus },
    { view: "clusters" as View, label: "Clusters", icon: HardDrive },
    { view: "workers" as View, label: "Workers", icon: Users },
    { view: "history" as View, label: "History", icon: History },
    { view: "settings" as View, label: "Settings", icon: Settings },
  ];
  const selected = view === "job-detail" ? "jobs" : view === "cluster-detail" ? "clusters" : view;

  return (
    <>
      {open && <button className="sidebar-scrim" aria-label="Close navigation" onClick={close} />}
      <aside className={`sidebar${open ? " sidebar-open" : ""}`}>
        <button className="brand" onClick={() => navigate("jobs")}>
          <span className="brand-grid">{Array.from({ length: 9 }).map((_, index) => <i key={index} />)}</span>
          <span>PulseGrid</span>
        </button>
        <nav className="nav-list">
          {nav.map((item) => {
            const Icon = item.icon;
            return (
              <button
                key={item.view}
                className={`nav-item${selected === item.view ? " active" : ""}`}
                onClick={() => { navigate(item.view); close(); }}
              >
                <Icon size={20} />
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>
        <div className="sidebar-bottom">
          <button className="health-card">
            <span className="health-line"><span className="health-dot" />System healthy</span>
            <small>All systems operating normally</small>
            <ChevronRight size={15} />
          </button>
          <div className="quick-stats">
            <strong>Quick stats</strong>
            <span><HardDrive size={16} />Clusters <b>3</b></span>
            <span><Users size={16} />Workers <b>27</b></span>
            <span><CalendarDays size={16} />Jobs (24h) <b>128</b></span>
            <button>View metrics <ArrowRight size={15} /></button>
          </div>
        </div>
      </aside>
    </>
  );
}

function Topbar({ openMenu, wsStatus }: { openMenu: () => void; wsStatus: string }) {
  return (
    <header className="topbar">
      <IconButton label="Open navigation" onClick={openMenu}><Menu size={20} /></IconButton>
      <label className="global-search">
        <Search size={18} />
        <input placeholder="Search jobs, clusters, workers..." />
        <kbd>⌘ K</kbd>
      </label>
      <div className="topbar-actions">
        <span className="top-status"><span className="health-dot" />System healthy</span>
        <span className="top-status websocket"><span className="health-dot" />WebSocket {wsStatus}</span>
        <button className="notification-button" aria-label="Notifications"><Bell size={20} /><i>2</i></button>
        <span className="avatar">AD</span>
        <strong>Alice Doe</strong>
        <ChevronDown size={15} />
      </div>
    </header>
  );
}

function AppShell({ children, view, wsStatus }: { children: ReactNode; view: View; wsStatus: string }) {
  const [menuOpen, setMenuOpen] = useState(false);
  return (
    <div className="app-shell">
      <Sidebar view={view} open={menuOpen} close={() => setMenuOpen(false)} />
      <Topbar openMenu={() => setMenuOpen(true)} wsStatus={wsStatus} />
      <main className="main-content">{children}</main>
    </div>
  );
}

function PageHeader({ title, subtitle, actions }: { title: string; subtitle: string; actions?: ReactNode }) {
  return (
    <div className="page-header">
      <div><h1>{title}</h1><p>{subtitle}</p></div>
      {actions && <div className="page-actions">{actions}</div>}
    </div>
  );
}

function JobsPage({ jobs }: { jobs: Job[] }) {
  return (
    <>
      <PageHeader
        title="Jobs"
        subtitle="Search, filter, and monitor distributed jobs"
        actions={<button className="primary-button" onClick={() => navigate("create")}><Plus size={18} />New Job</button>}
      />
      <div className="filter-bar">
        <SearchField placeholder="Search jobs..." />
        <FilterControl>Status</FilterControl>
        <FilterControl>Region</FilterControl>
        <FilterControl>Priority</FilterControl>
        <FilterControl wide><CalendarDays size={17} />May 20 – May 22, 2025</FilterControl>
        <button className="clear-button"><Filter size={16} />Clear filters</button>
      </div>
      <section className="table-card">
        <div className="data-table jobs-table">
          <div className="table-row table-head">
            <span><EmptyCheckbox /></span><span>Name</span><span>Status</span><span>Region</span><span>Priority</span><span>Created ↓</span><span>Duration</span><span />
          </div>
          {jobs.map((job, index) => (
            <button className={`table-row${index === 0 ? " selected" : ""}`} key={job.id} onClick={() => navigate("job-detail", job.id)}>
              <span><EmptyCheckbox /></span>
              <span className="name-cell"><JobTypeIcon type={job.type} /><span><strong>{job.name}</strong><small>{job.id}</small></span></span>
              <span><StatusBadge status={job.status} /></span>
              <Region name={job.region} />
              <span>{job.priority}</span>
              <span>{job.created}</span>
              <span>{job.duration}</span>
              <span><Ellipsis size={18} /></span>
            </button>
          ))}
        </div>
        <TableFooter text={jobs.length ? `Showing 1 to ${jobs.length} of ${jobs.length} jobs` : "No jobs yet"} />
      </section>
    </>
  );
}

function JobRuntimeDetailPage({ jobId }: { jobId: string | null }) {
  const queryClient = useQueryClient();
  const { data: job } = useQuery({ queryKey: ["job", jobId], queryFn: () => getJob(jobId as string), enabled: Boolean(jobId) });
  const { data: attempts = [] } = useQuery({ queryKey: ["job-attempts", jobId], queryFn: () => listJobAttempts(jobId as string), enabled: Boolean(jobId) });
  const { data: events = [] } = useQuery({ queryKey: ["job-events", jobId], queryFn: () => listJobEvents(jobId as string), enabled: Boolean(jobId) });
  const latestAttempt = attempts.at(-1);
  const { data: stdout } = useQuery({
    queryKey: ["job-log", jobId, latestAttempt?.attemptId, "stdout"],
    queryFn: () => tailAttemptLog(jobId as string, latestAttempt?.attemptId as string, "stdout", 80),
    enabled: Boolean(jobId && latestAttempt?.attemptId && latestAttempt.stdoutLog),
  });
  const cancelMutation = useMutation({
    mutationFn: () => cancelJob(jobId as string),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ["jobs"] });
      queryClient.invalidateQueries({ queryKey: ["job", jobId] });
      queryClient.invalidateQueries({ queryKey: ["job-attempts", jobId] });
      queryClient.invalidateQueries({ queryKey: ["job-events", jobId] });
    },
  });
  const terminal = job ? ["SUCCEEDED", "FAILED", "TIMED_OUT", "CANCELLED", "DEAD_LETTER"].includes(job.status) : true;
  const steps = timelineSteps(job, events);

  if (!jobId) {
    return (
      <>
        <button className="back-link" onClick={() => navigate("jobs")}><ArrowLeft size={16} />Back to Jobs</button>
        <section className="panel"><h2>No job selected</h2><p>Choose a job from the jobs table to inspect its runtime state.</p></section>
      </>
    );
  }

  return (
    <>
      <button className="back-link" onClick={() => navigate("jobs")}><ArrowLeft size={16} />Back to Jobs</button>
      <div className="detail-header">
        <div>
          <div className="title-line"><h1>{job?.name ?? "Loading job..."}</h1>{job && <StatusBadge status={titleCaseStatus(job.status)} />}</div>
          <p>Job ID: <b>{jobId}</b> <Copy size={14} /> <i /> Region: <Region name={job?.preferredRegion || "any"} /> <i /> Priority: {job?.priority ?? "-"} <i /> Created: {formatDate(job?.queuedAt)}</p>
        </div>
        <div className="page-actions">
          <button className="danger-button" disabled={terminal || cancelMutation.isPending} onClick={() => cancelMutation.mutate()}><CircleStop size={17} />Cancel Job</button>
          <button className="secondary-button" onClick={() => navigate("create")}><Copy size={17} />Clone</button>
          <button className="secondary-button" onClick={() => document.getElementById("job-logs")?.scrollIntoView({ behavior: "smooth" })}><FileText size={17} />Open Logs</button>
          <IconButton label="More actions"><Ellipsis size={19} /></IconButton>
        </div>
      </div>
      {cancelMutation.error && <div className="inline-error">{errorMessage(cancelMutation.error)}</div>}
      <div className="tabs">
        {["Overview", "Configuration", "Resources", "Attempts", "Metrics", "Logs", "Events"].map((tab, index) => <button className={index === 0 ? "active" : ""} key={tab}>{tab}</button>)}
      </div>
      <section className="panel execution-panel">
        <h2>Execution timeline</h2>
        <div className="timeline">
          {steps.map(([label, time, state], index) => (
            <div className={`timeline-step ${state}`} key={`${label}-${time}`}>
              <span>{state === "done" ? <Check size={17} /> : state === "current" ? <i /> : null}</span>
              {index < steps.length - 1 && <b />}
              <strong>{label}</strong><small>{time}</small>
            </div>
          ))}
        </div>
      </section>
      <div className="two-column">
        <section className="panel">
          <h2>Summary</h2>
          <div className="definition-grid">
            <span>Image</span><b>{job?.image ?? "-"}</b><span>Command</span><b>{job?.command ?? "-"}</b>
            <span>Region</span><b><Region name={job?.preferredRegion || "any"} /></b><span>Priority</span><b>{job?.priority ?? "-"}</b>
            <span>Start time</span><b>{formatDate(job?.startedAt)}</b><span>Duration</span><b>{durationLabel(job?.startedAt, job?.finishedAt, job?.status)}</b>
            <span>Worker</span><b>{latestAttempt?.workerName ?? "Unassigned"}</b><span>Retries</span><b>{job?.retryCount ?? 0} / {job?.maxRetries ?? 0}</b>
          </div>
        </section>
        <section className="panel">
          <div className="panel-title"><h2>Attempts</h2><span>{attempts.length} total</span></div>
          <div className="mini-table">
            <span>Attempt</span><span>Status</span><span>Started</span><span>Duration</span>
            {attempts.length ? attempts.map((attempt) => (
              <Fragment key={attempt.attemptId}>
                <b>{attempt.attemptNumber}</b><StatusBadge status={titleCaseStatus(attempt.status)} /><span>{formatDate(attempt.startedAt)}</span><span>{durationLabel(attempt.startedAt, attempt.finishedAt, attempt.status)}</span>
              </Fragment>
            )) : <><b>-</b><span>No attempts yet</span><span>-</span><span>-</span></>}
          </div>
          <h3 className="related-title">Related</h3>
          <div className="related-row"><span>Cluster</span><Region name={latestAttempt?.region || job?.preferredRegion || "any"} /><span>Mode</span><b>{job?.regionMode ?? "ANY"}</b></div>
        </section>
      </div>
      <section className="panel log-panel" id="job-logs">
        <div className="panel-title"><h2>Log preview</h2><span>Showing last {stdout?.lines.length ?? 0} lines <button className="secondary-button" onClick={() => queryClient.invalidateQueries({ queryKey: ["job-log", jobId] })}>Refresh logs <ExternalLink size={14} /></button></span></div>
        <pre>{stdout?.available ? stdout.lines.join("\n") : "Logs will appear here once a worker writes stdout for this attempt."}</pre>
      </section>
      <section className="panel">
        <div className="panel-title"><h2>Events</h2><span>{events.length} recorded</span></div>
        <div className="mini-table compact-jobs">
          <span>Event</span><span>Attempt</span><span>Time</span><span>Message</span>
          {events.length ? events.map((event) => (
            <Fragment key={event.eventId}>
              <b>{event.eventType}</b><span>{event.attemptId?.slice(0, 8) ?? "-"}</span><span>{formatDate(event.createdAt)}</span><span>{eventMessage(event)}</span>
            </Fragment>
          )) : <><b>-</b><span>-</span><span>-</span><span>No events yet</span></>}
        </div>
      </section>
    </>
  );
}

function timelineSteps(job?: ApiJobDetail, events: ApiJobEvent[] = []): [string, string, string][] {
  if (!job) {
    return [["Loading", "-", "current"], ["Queued", "-", "future"], ["Running", "-", "future"], ["Finished", "-", "future"]];
  }
  const eventSteps = events.slice(-4).map((event) => [titleCaseStatus(event.eventType.replace(".", "_")), formatDate(event.createdAt), "done"] as [string, string, string]);
  if (eventSteps.length) {
    const last = eventSteps[eventSteps.length - 1];
    eventSteps[eventSteps.length - 1] = [last[0], last[1], ["SUCCEEDED", "FAILED", "TIMED_OUT", "CANCELLED", "DEAD_LETTER"].includes(job.status) ? "done" : "current"];
    return eventSteps;
  }
  return [
    ["Queued", formatDate(job.queuedAt), "done"],
    ["Routed", formatDate(job.routedAt), job.routedAt ? "done" : "future"],
    ["Running", formatDate(job.startedAt), job.startedAt ? "current" : "future"],
    [titleCaseStatus(job.status), formatDate(job.finishedAt), job.finishedAt ? "done" : "future"],
  ];
}

function eventMessage(event: ApiJobEvent) {
  const reason = event.payload?.failureReason ?? event.payload?.reason;
  if (typeof reason === "string" && reason) return reason;
  const workerName = event.payload?.workerName;
  if (typeof workerName === "string" && workerName) return workerName;
  return titleCaseStatus(event.eventType.replace(".", "_"));
}

function errorMessage(error: unknown) {
  if (error instanceof ApiError) {
    const fieldMessages = error.body?.fields ? Object.values(error.body.fields).join(" ") : "";
    return [error.body?.message, fieldMessages].filter(Boolean).join(" ");
  }
  return error instanceof Error ? error.message : "Something went wrong.";
}

type JobDraft = {
  name: string;
  image: string;
  command: string;
  requestedCpu: string;
  requestedMemoryMb: string;
  requestedVramMb: string;
  timeoutSeconds: string;
  priority: string;
  maxRetries: string;
  regionMode: string;
  preferredRegion: string;
  estimatedRuntimeSeconds: string;
};

const defaultDraft: JobDraft = {
  name: "Example sleep job",
  image: "alpine:latest",
  command: "sh -c \"echo hello from PulseGrid && sleep 5\"",
  requestedCpu: "1",
  requestedMemoryMb: "256",
  requestedVramMb: "",
  timeoutSeconds: "60",
  priority: "0",
  maxRetries: "1",
  regionMode: "PREFER",
  preferredRegion: "eu",
  estimatedRuntimeSeconds: "",
};

function CreateJobWorkflowPage() {
  const queryClient = useQueryClient();
  const [step, setStep] = useState(1);
  const [draft, setDraft] = useState<JobDraft>(defaultDraft);
  const [advancedOpen, setAdvancedOpen] = useState(false);
  const [draftSaved, setDraftSaved] = useState(false);
  const mutation = useMutation({
    mutationFn: () => submitJob({
      userId: "00000000-0000-0000-0000-000000000001",
      name: draft.name,
      image: draft.image,
      command: draft.command,
      environment: {},
      preferredRegion: draft.regionMode === "ANY" ? null : draft.preferredRegion,
      regionMode: draft.regionMode,
      requestedCpu: Number(draft.requestedCpu),
      requestedMemoryMb: Number(draft.requestedMemoryMb),
      requestedVramMb: draft.requestedVramMb ? Number(draft.requestedVramMb) : null,
      priority: Number(draft.priority),
      timeoutSeconds: Number(draft.timeoutSeconds),
      maxRetries: Number(draft.maxRetries),
      estimatedRuntimeSeconds: draft.estimatedRuntimeSeconds ? Number(draft.estimatedRuntimeSeconds) : null,
      scheduledFor: null,
      tags: {},
    }),
    onSuccess: (result) => {
      queryClient.invalidateQueries({ queryKey: ["jobs"] });
      navigate("job-detail", result.jobId);
    },
  });
  const updateDraft = (field: keyof JobDraft) => (event: ChangeEvent<HTMLInputElement | HTMLSelectElement>) => {
    setDraft((current) => ({ ...current, [field]: event.target.value }));
    setDraftSaved(false);
  };
  const stepInfo = [["Basics", "Job details and inputs"], ["Resources", "Compute and runtime resources"], ["Execution", "Scheduling and behavior"], ["Review", "Confirm and submit"]];

  return (
    <>
      <PageHeader title="Create Job" subtitle="Configure your job in a few simple steps" />
      <div className="stepper">
        {stepInfo.map(([title, subtitle], index) => (
          <button className={step === index + 1 ? "active" : step > index + 1 ? "complete" : ""} key={title} onClick={() => setStep(index + 1)}>
            <span>{step > index + 1 ? <Check size={17} /> : index + 1}</span>
            <div><strong>{title}</strong><small>{subtitle}</small></div>
          </button>
        ))}
      </div>
      <form className="panel create-panel" onSubmit={(event) => { event.preventDefault(); mutation.mutate(); }}>
        <div className="section-heading"><h2>{step === 1 ? "Job basics" : step === 2 ? "Resource requirements" : step === 3 ? "Execution behavior" : "Review job"}</h2><p>{step === 2 ? "Define the compute and runtime resources for your job." : "Configure the values used by the scheduler and worker."}</p></div>
        {mutation.error && <div className="inline-error">{errorMessage(mutation.error)}</div>}
        {draftSaved && <div className="inline-success">Draft saved locally for this session.</div>}
        <div className="form-grid">
          {step === 1 && (
            <>
              <label>Name<input name="name" value={draft.name} onChange={updateDraft("name")} /></label>
              <label>Container image<input name="image" value={draft.image} onChange={updateDraft("image")} /></label>
              <label className="span-2">Command<input name="command" value={draft.command} onChange={updateDraft("command")} /></label>
            </>
          )}
          {step === 2 && (
            <>
              <label>CPU vCores<input name="requestedCpu" type="number" min="1" value={draft.requestedCpu} onChange={updateDraft("requestedCpu")} /><small>Number of virtual CPU cores</small></label>
              <label>Memory (MB)<input name="requestedMemoryMb" type="number" min="1" value={draft.requestedMemoryMb} onChange={updateDraft("requestedMemoryMb")} /><small>Amount of RAM in megabytes</small></label>
              <label>VRAM (MB) <i>(optional)</i><input name="requestedVramMb" type="number" min="0" value={draft.requestedVramMb} onChange={updateDraft("requestedVramMb")} /><small>Leave blank unless the job needs GPU memory</small></label>
              <label>Timeout (Seconds)<input name="timeoutSeconds" type="number" min="1" value={draft.timeoutSeconds} onChange={updateDraft("timeoutSeconds")} /><small>Maximum time before job times out</small></label>
            </>
          )}
          {step === 3 && (
            <>
              <label>Priority<select name="priority" value={draft.priority} onChange={updateDraft("priority")}><option value="0">Normal</option><option value="1">High</option><option value="2">Urgent</option></select><small>Higher priority jobs are scheduled first</small></label>
              <label>Max Retries<input name="maxRetries" type="number" min="0" value={draft.maxRetries} onChange={updateDraft("maxRetries")} /><small>Number of times to retry on failure</small></label>
              <label>Region Mode<select name="regionMode" value={draft.regionMode} onChange={updateDraft("regionMode")}><option value="ANY">Any</option><option value="PREFER">Preferred</option><option value="REQUIRE">Required</option></select><small>How strictly to use the preferred region</small></label>
              <label>Preferred Region<select name="preferredRegion" value={draft.preferredRegion} onChange={updateDraft("preferredRegion")} disabled={draft.regionMode === "ANY"}><option value="eu">Europe local</option><option value="am">Americas local</option></select><small>Regions seeded in the local backend</small></label>
            </>
          )}
          {step === 4 && (
            <>
              <label>Name<input value={draft.name} onChange={updateDraft("name")} /></label>
              <label>Image<input value={draft.image} onChange={updateDraft("image")} /></label>
              <label className="span-2">Command<input value={draft.command} onChange={updateDraft("command")} /></label>
              <label>Resources<input value={`${draft.requestedCpu} CPU, ${draft.requestedMemoryMb} MB`} readOnly /></label>
              <label>Placement<input value={draft.regionMode === "ANY" ? "Any region" : `${draft.regionMode} ${draft.preferredRegion}`} readOnly /></label>
            </>
          )}
        </div>
        <button type="button" className="advanced-row" onClick={() => setAdvancedOpen((open) => !open)}><Settings size={18} /><span><strong>Advanced settings (optional)</strong><small>Fine-tune runtime estimates before submission</small></span><ChevronDown size={17} /></button>
        {advancedOpen && (
          <div className="form-grid advanced-grid">
            <label>Estimated runtime (Seconds)<input type="number" min="1" value={draft.estimatedRuntimeSeconds} onChange={updateDraft("estimatedRuntimeSeconds")} /><small>Optional hint for scheduling experiments</small></label>
          </div>
        )}
        <div className="form-actions">
          <button type="button" className="secondary-button" onClick={() => setStep(Math.max(1, step - 1))}><ArrowLeft size={16} />Back</button>
          <span />
          <button type="button" className="secondary-button" onClick={() => { sessionStorage.setItem("pulsegrid.jobDraft", JSON.stringify(draft)); setDraftSaved(true); }}><Save size={16} />Save draft</button>
          {step < 4 ? <button type="button" className="primary-button" onClick={() => setStep(step + 1)}>Next <ArrowRight size={17} /></button> : <button className="primary-button" disabled={mutation.isPending}>Submit Job <ArrowRight size={17} /></button>}
        </div>
      </form>
    </>
  );
}

function ClustersPage({ clusters }: { clusters: Cluster[] }) {
  return (
    <>
      <PageHeader title="Clusters" subtitle="Browse regions, health, and capacity" />
      <div className="filter-bar">
        <SearchField placeholder="Search clusters..." />
        <FilterControl>Region</FilterControl><FilterControl>Status</FilterControl><FilterControl>Capacity</FilterControl>
        <button className="clear-button"><Filter size={16} />Clear filters</button>
      </div>
      <section className="table-card">
        <div className="data-table clusters-table">
          <div className="table-row table-head"><span><EmptyCheckbox /></span><span>Cluster Name ↓</span><span>Region</span><span>Status</span><span>Workers</span><span>Available CPU</span><span>Memory</span><span>Running Jobs</span><span>Last Capacity Report ↓</span><span /></div>
          {clusters.map((cluster) => (
            <button className="table-row" key={cluster.id} onClick={() => navigate("cluster-detail", cluster.id)}>
              <span><EmptyCheckbox /></span>
              <span className="name-cell"><span className="resource-icon"><Server size={19} /></span><span><strong>{cluster.name}</strong><small>{cluster.name}</small></span></span>
              <span>{cluster.region}</span><span><StatusBadge status={cluster.status} /></span><span>{cluster.workers}</span>
              <span className="capacity-cell"><b>{cluster.cpu}</b><small>{cluster.cpuFree}% available</small><ProgressBar value={cluster.cpuFree} warning={cluster.status === "Degraded"} /></span>
              <span className="capacity-cell"><b>{cluster.memory}</b><small>{cluster.memoryFree}% available</small><ProgressBar value={cluster.memoryFree} warning={cluster.status === "Degraded"} /></span>
              <span>{cluster.jobs}</span><span>{cluster.report}</span><span><Ellipsis size={18} /></span>
            </button>
          ))}
        </div>
        <TableFooter text={clusters.length ? `Showing 1 to ${clusters.length} of ${clusters.length} clusters` : "No clusters configured"} />
      </section>
    </>
  );
}

function ClusterDetailPage({ clusterId, clusters, workers, jobs }: { clusterId: string | null; clusters: Cluster[]; workers: Worker[]; jobs: Job[] }) {
  const cluster = clusters.find((item) => item.id === clusterId) ?? clusters[0] ?? demoClusters[0];
  const clusterWorkers = workers.filter((worker) => worker.cluster === cluster.region || worker.cluster === cluster.name);
  const recentJobs = jobs.filter((job) => job.region === cluster.region || job.region === "any").slice(0, 5);
  return (
    <>
      <button className="back-link" onClick={() => navigate("clusters")}><ArrowLeft size={16} />Back to Clusters</button>
      <div className="detail-header">
        <div><div className="title-line"><h1>{cluster.name}</h1><StatusBadge status={cluster.status} /></div><p>Region: {cluster.region} <i /> Workers: {cluster.workers} <i /> Last report {cluster.report}</p></div>
        <div className="page-actions"><button className="secondary-button" onClick={() => navigate("workers")}><Users size={17} />View Workers</button><button className="secondary-button" onClick={() => navigate("jobs")}><Gauge size={17} />View Jobs</button><IconButton label="More actions"><Ellipsis size={19} /></IconButton></div>
      </div>
      <div className="tabs">{["Overview", "Workers", "Capacity", "Recent Jobs", "Events"].map((tab, index) => <button className={index === 0 ? "active" : ""} key={tab}>{tab}</button>)}</div>
      <div className="two-column cluster-overview">
        <section className="panel capacity-panel">
          <h2>Capacity</h2>
          <div className="capacity-metric"><Cpu size={24} /><span><b>CPU</b><ProgressBar value={100 - cluster.cpuFree} /><small>{cluster.cpuFree}% available</small></span><strong>{100 - cluster.cpuFree}% used</strong></div>
          <div className="capacity-metric"><HardDrive size={24} /><span><b>Memory</b><ProgressBar value={100 - cluster.memoryFree} /><small>{cluster.memoryFree}% available</small></span><strong>{100 - cluster.memoryFree}% used</strong></div>
          <div className="capacity-report"><Clock3 size={16} />Last capacity report <span>{cluster.report}</span></div>
        </section>
        <section className="panel worker-health">
          <div className="panel-title"><h2>Worker health</h2><FilterControl>All workers</FilterControl></div>
          <div className="health-content">
            <div className="health-list"><span><i className="green" />Healthy <b>{clusterWorkers.filter((worker) => worker.status === "Healthy").length}</b><em /></span><span><i className="amber" />Degraded <b>{clusterWorkers.filter((worker) => ["Degraded", "Suspect", "Draining"].includes(worker.status)).length}</b><em /></span><span><i className="red" />Unhealthy <b>{clusterWorkers.filter((worker) => worker.status === "Unhealthy").length}</b><em /></span><span><i className="gray" />Offline <b>{clusterWorkers.filter((worker) => worker.status === "Offline").length}</b><em /></span></div>
            <div className="donut"><strong>{clusterWorkers.length}</strong><span>Total</span></div>
          </div>
          <div className="normal-banner"><CheckCircle2 size={17} />Cluster is operating normally</div>
        </section>
        <section className="panel"><div className="panel-title"><h2>Recent jobs</h2><button className="text-button" onClick={() => navigate("jobs")}>View all jobs <ArrowRight size={15} /></button></div><CompactJobs jobs={recentJobs.length ? recentJobs : jobs.slice(0, 5)} /></section>
        <section className="panel"><div className="panel-title"><h2>Workers</h2><button className="text-button" onClick={() => navigate("workers")}>View all workers <ArrowRight size={15} /></button></div><div className="mini-table worker-mini"><span>Worker</span><span>Status</span><span>CPU</span><span>Memory</span>{(clusterWorkers.length ? clusterWorkers : workers).slice(0, 5).map((worker) => <Fragment key={worker.id}><b>{worker.name}</b><StatusBadge status={worker.status} /><span>{worker.cpu}%</span><span>{worker.memory}%</span></Fragment>)}</div></section>
      </div>
    </>
  );
}

function CompactJobs({ jobs }: { jobs: Job[] }) {
  return <div className="mini-table compact-jobs"><span>Name</span><span>Status</span><span>Region</span><span>Duration</span>{jobs.slice(0, 5).map((job) => <Fragment key={job.id}><b>{job.name}<small>{job.id}</small></b><StatusBadge status={job.status} /><Region name={job.region} /><span>{job.duration}</span></Fragment>)}</div>;
}

function WorkersPage({ workers }: { workers: Worker[] }) {
  return (
    <>
      <PageHeader title="Workers" subtitle="Browse worker nodes, health, and current load" />
      <div className="filter-bar">
        <SearchField placeholder="Search workers..." /><FilterControl>All regions</FilterControl><FilterControl>All clusters</FilterControl><FilterControl>All statuses</FilterControl><FilterControl>All availability</FilterControl>
        <button className="clear-button"><Filter size={16} />Clear filters</button>
      </div>
      <section className="table-card">
        <div className="data-table workers-table">
          <div className="table-row table-head"><span>Worker Name</span><span>Cluster</span><span>Status</span><span>CPU</span><span>Memory</span><span>Running Jobs</span><span>Last Heartbeat</span><span>Actions</span></div>
          {workers.map((worker) => (
            <div className="table-row" key={worker.id}>
              <span className="name-cell"><Server size={20} /><span><strong>{worker.name}</strong><small>{worker.id}</small></span></span>
              <Region name={worker.cluster} /><span><StatusBadge status={worker.status} /></span>
              <span className="capacity-cell"><b>{worker.cpu}%</b><ProgressBar value={worker.cpu} warning={workerStatusNeedsAttention(worker.status)} /></span>
              <span className="capacity-cell"><b>{worker.memory}%</b><ProgressBar value={worker.memory} warning={workerStatusNeedsAttention(worker.status)} /></span>
              <span>{worker.runningJobs}</span><span>May 22, 2025 10:24:31 AM<small>{worker.heartbeat}</small></span><span><Ellipsis size={18} /></span>
            </div>
          ))}
        </div>
        <TableFooter text={workers.length ? `Showing 1 to ${workers.length} of ${workers.length} workers` : "No workers registered"} />
      </section>
    </>
  );
}

function HistoryPage({ jobs }: { jobs: Job[] }) {
  const [drawerOpen, setDrawerOpen] = useState(true);
  return (
    <div className={drawerOpen ? "history-layout drawer-visible" : "history-layout"}>
      <div className="history-main">
        <PageHeader title="History" subtitle="Review completed, failed, and cancelled job activity" />
        <div className="filter-bar compact">
          <SearchField placeholder="Search history..." /><FilterControl>All Statuses</FilterControl><FilterControl>All Regions</FilterControl><FilterControl wide><CalendarDays size={17} />May 15 – May 22, 2025</FilterControl><FilterControl>All Types</FilterControl>
        </div>
        <section className="table-card">
          <div className="data-table history-table">
            <div className="table-row table-head"><span><EmptyCheckbox /></span><span>Name</span><span>Final Status</span><span>Region</span><span>Started ↓</span><span>Finished</span><span>Duration</span><span>Attempts</span><span>Triggered By</span></div>
            {jobs.map((job, index) => (
              <button className={`table-row${index === 0 ? " selected" : ""}`} key={job.id} onClick={() => setDrawerOpen(true)}>
                <span><EmptyCheckbox /></span><span className="name-cell"><JobTypeIcon type={job.type} /><span><strong>{job.name}</strong><small>{job.id}</small></span></span>
                <span><StatusBadge status={job.status === "Running" || job.status === "Queued" ? "Succeeded" : job.status} /></span><Region name={job.region} /><span>{job.created}</span><span>May 22, 10:26:43 AM</span><span>{job.duration}</span><span>1</span><span>alice@pulsegrid.dev</span>
              </button>
            ))}
          </div>
          <TableFooter text={jobs.length ? `Showing 1 to ${jobs.length} of ${jobs.length} jobs` : "No history yet"} />
        </section>
      </div>
      {drawerOpen && <HistoryDrawer close={() => setDrawerOpen(false)} />}
    </div>
  );
}

function HistoryDrawer({ close }: { close: () => void }) {
  return (
    <aside className="detail-drawer">
      <div className="drawer-header"><Terminal size={25} /><div><div className="title-line"><h2>Example sleep job</h2><StatusBadge status="Succeeded" /></div><p>ID: job_8f3a1c2d <Copy size={13} /></p><small>Started May 22, 2025, 10:24:31 AM</small></div><IconButton label="Close detail panel" onClick={close}><X size={18} /></IconButton></div>
      <div className="tabs compact-tabs">{["Overview", "Attempts", "Logs", "Events"].map((tab, index) => <button className={index === 0 ? "active" : ""} key={tab}>{tab}</button>)}</div>
      <section className="panel"><h3>Status Timeline</h3><div className="vertical-timeline">{["Submitted", "Queued", "Running", "Succeeded"].map((item) => <div key={item}><span><Check size={13} /></span><b>{item}</b><small>May 22, 2025, 10:24:31 AM</small></div>)}</div></section>
      <section className="panel"><h3>Job Details</h3><div className="drawer-definition"><span>Type<b>Command</b></span><span>Worker<b>worker-07</b></span><span>Command<b>python -c "print('hello pulsegrid')"</b></span><span>Image<b>python:3.11-slim</b></span><span>Region<b><Region name="eu-west-1" /></b></span><span>Attempts<b>1</b></span><span>Priority<b>0</b></span><span>Labels<b><em>example</em></b></span></div></section>
      <div className="drawer-actions"><button className="secondary-button"><Copy size={16} />Clone Job</button><button className="secondary-button"><FileText size={16} />Open Logs <ExternalLink size={14} /></button></div>
    </aside>
  );
}

function SettingsPage() {
  return (
    <>
      <PageHeader title="Settings" subtitle="Manage workspace preferences and defaults" />
      <div className="settings-layout">
        <nav className="settings-nav">{[["General", Settings], ["Notifications", BellRing], ["Job Defaults", Workflow], ["API Access", KeyRound], ["Appearance", SlidersHorizontal]].map(([label, Icon], index) => <button className={index === 0 ? "active" : ""} key={String(label)}><Icon size={18} />{String(label)}</button>)}</nav>
        <div className="settings-content">
          <section className="panel"><div className="section-heading"><h2>General Preferences</h2><p>Configure your default preferences for the workspace.</p></div><div className="form-grid settings-grid"><label>Default Preferred Region<select><option>🇪🇺 eu-central-1</option></select><small>Region used when creating new jobs</small></label><label>Default Region Mode<select><option>Preferred</option></select><small>How strictly to use the preferred region</small></label><label>Default Timeout<input defaultValue="60 sec" /><small>Maximum time before job times out</small></label><label>Default Max Retries<select><option>3</option></select><small>Number of times to retry on failure</small></label></div></section>
          <section className="panel"><div className="section-heading"><h2>Notifications</h2><p>Choose how and when you want to be notified.</p></div><div className="toggle-grid"><Toggle label="Job status notifications" detail="Get notified when jobs start, succeed, fail, or are cancelled." /><Toggle label="Email notifications" detail="Send notifications to your email address." /><Toggle label="System notifications" detail="Receive alerts about system issues and maintenance." /><label>Digest frequency<select><option>Hourly</option></select></label></div></section>
          <section className="panel"><div className="section-heading"><h2>API Access</h2><p>Manage your API tokens for programmatic access.</p></div><label className="token-field">Personal API Token<span><input value="pg_********************************_a1b2c3d4" readOnly /><IconButton label="Show token"><Eye size={16} /></IconButton><button className="secondary-button"><Copy size={15} />Copy</button><button className="secondary-button rotate-button"><RefreshCw size={15} />Rotate Token</button></span><small>Created May 15, 2025 • Last used 2 hours ago</small></label></section>
          <section className="panel"><div className="section-heading"><h2>Profile</h2><p>Manage your personal profile information.</p></div><div className="form-grid settings-grid"><label>Full Name<input defaultValue="Alice Doe" /></label><label>Email Address<input defaultValue="alice.doe@pulsegrid.dev" /></label></div></section>
          <div className="settings-actions"><button className="secondary-button">Cancel</button><button className="primary-button">Save Changes</button></div>
        </div>
      </div>
    </>
  );
}

function Toggle({ label, detail }: { label: string; detail: string }) {
  const [enabled, setEnabled] = useState(true);
  return <button className="toggle-row" onClick={() => setEnabled(!enabled)}><span><b>{label}</b><small>{detail}</small></span><i className={enabled ? "toggle enabled" : "toggle"}><em /></i></button>;
}

function Dashboard() {
  const queryClient = useQueryClient();
  const { data: fetchedJobs = [], isError: jobsOffline } = useQuery({ queryKey: ["jobs"], queryFn: fetchJobs });
  const { data: fetchedClusters = [], isError: clustersOffline } = useQuery({ queryKey: ["clusters"], queryFn: fetchClusters });
  const { data: fetchedWorkers = [], isError: workersOffline } = useQuery({ queryKey: ["workers"], queryFn: fetchWorkers });
  const jobs = jobsOffline ? demoJobs : fetchedJobs;
  const clusters = clustersOffline ? demoClusters : fetchedClusters;
  const workers = workersOffline ? demoWorkers : fetchedWorkers;
  const [view, setView] = useState<View>(viewFromHash);
  const [wsStatus, setWsStatus] = useState("connecting");

  useEffect(() => {
    const onHash = () => setView(viewFromHash());
    window.addEventListener("hashchange", onHash);
    if (!window.location.hash) navigate("jobs");
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  useEffect(() => {
    let socket: WebSocket | undefined;
    try {
      socket = new WebSocket(`${window.location.protocol === "https:" ? "wss" : "ws"}://${window.location.host}/ws`);
      socket.onopen = () => setWsStatus("connected");
      socket.onmessage = (event) => {
        try {
          const payload = JSON.parse(event.data) as { kind?: string; jobId?: string };
          if (payload.kind === "job-event") {
            queryClient.invalidateQueries({ queryKey: ["jobs"] });
            queryClient.invalidateQueries({ queryKey: ["clusters"] });
            queryClient.invalidateQueries({ queryKey: ["workers"] });
            if (payload.jobId) {
              queryClient.invalidateQueries({ queryKey: ["job", payload.jobId] });
              queryClient.invalidateQueries({ queryKey: ["job-attempts", payload.jobId] });
              queryClient.invalidateQueries({ queryKey: ["job-events", payload.jobId] });
            }
          }
        } catch {
          queryClient.invalidateQueries({ queryKey: ["jobs"] });
        }
      };
      socket.onclose = () => setWsStatus("disconnected");
      socket.onerror = () => setWsStatus("disconnected");
    } catch {
      setWsStatus("disconnected");
    }
    return () => socket?.close();
  }, [queryClient]);

  const content = useMemo(() => {
    const selectedJobId = selectedJobIdFromHash() ?? jobs[0]?.id ?? null;
    const selectedClusterId = selectedClusterIdFromHash() ?? clusters[0]?.id ?? null;
    switch (view) {
      case "job-detail": return <JobRuntimeDetailPage jobId={selectedJobId} />;
      case "create": return <CreateJobWorkflowPage />;
      case "clusters": return <ClustersPage clusters={clusters} />;
      case "cluster-detail": return <ClusterDetailPage clusterId={selectedClusterId} clusters={clusters} workers={workers} jobs={jobs} />;
      case "workers": return <WorkersPage workers={workers} />;
      case "history": return <HistoryPage jobs={jobs} />;
      case "settings": return <SettingsPage />;
      default: return <JobsPage jobs={jobs} />;
    }
  }, [clusters, jobs, view, workers]);

  return <AppShell view={view} wsStatus={wsStatus}>{content}</AppShell>;
}

export default function App() {
  const [publicRoute, setPublicRoute] = useState(publicRouteFromHash);

  useEffect(() => {
    const updateRoute = () => setPublicRoute(publicRouteFromHash());
    window.addEventListener("hashchange", updateRoute);
    return () => window.removeEventListener("hashchange", updateRoute);
  }, []);

  if (publicRoute === "landing") return <LandingPage />;
  if (publicRoute === "signin") return <AuthPage mode="signin" />;
  if (publicRoute === "register") return <AuthPage mode="register" />;
  return <QueryClientProvider client={queryClient}><Dashboard /></QueryClientProvider>;
}
