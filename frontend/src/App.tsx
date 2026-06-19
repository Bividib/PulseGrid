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
import { FormEvent, Fragment, ReactNode, useEffect, useMemo, useState } from "react";
import { QueryClient, QueryClientProvider, useQuery } from "@tanstack/react-query";
import "./App.css";
import { AuthPage, LandingPage, publicRouteFromHash } from "./PublicPages";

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

type JobStatus = "Running" | "Queued" | "Succeeded" | "Failed" | "Cancelled";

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
  status: "Healthy" | "Degraded" | "Offline";
  cpu: number;
  memory: number;
  runningJobs: number;
  heartbeat: string;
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

const workers: Worker[] = [
  { id: "wrk_a1b2c3d4", name: "worker-07", cluster: "eu-central-1", status: "Healthy", cpu: 62, memory: 58, runningJobs: 2, heartbeat: "12s ago" },
  { id: "wrk_b2c3d4e5", name: "worker-02", cluster: "us-east-1", status: "Healthy", cpu: 48, memory: 45, runningJobs: 1, heartbeat: "15s ago" },
  { id: "wrk_c3d4e5f6", name: "worker-03", cluster: "eu-west-1", status: "Degraded", cpu: 76, memory: 71, runningJobs: 3, heartbeat: "24s ago" },
  { id: "wrk_d4e5f6g7", name: "worker-08", cluster: "us-west-2", status: "Healthy", cpu: 35, memory: 32, runningJobs: 0, heartbeat: "26s ago" },
  { id: "wrk_e5f6g7h8", name: "worker-11", cluster: "ap-southeast-1", status: "Healthy", cpu: 41, memory: 39, runningJobs: 1, heartbeat: "28s ago" },
  { id: "wrk_f6g7h8i9", name: "worker-05", cluster: "eu-central-1", status: "Offline", cpu: 0, memory: 0, runningJobs: 0, heartbeat: "3m 41s ago" },
  { id: "wrk_g7h8i9j0", name: "worker-09", cluster: "eu-west-1", status: "Degraded", cpu: 68, memory: 62, runningJobs: 2, heartbeat: "4m 12s ago" },
  { id: "wrk_h8i9j0k1", name: "worker-01", cluster: "us-east-1", status: "Healthy", cpu: 22, memory: 27, runningJobs: 0, heartbeat: "4m 31s ago" },
];

const clusters = [
  { name: "eu-west-1", region: "🇪🇺 Europe (Frankfurt)", status: "Healthy", workers: 32, cpu: "216 vCPU", cpuFree: 72, memory: "512 GiB", memoryFree: 68, jobs: 18, report: "May 22, 2025 10:24:31 AM" },
  { name: "eu-central-1", region: "🇪🇺 Europe (Frankfurt)", status: "Degraded", workers: 24, cpu: "128 vCPU", cpuFree: 38, memory: "256 GiB", memoryFree: 41, jobs: 9, report: "May 22, 2025 10:05:20 AM" },
  { name: "us-east-1", region: "🇺🇸 US East (N. Virginia)", status: "Healthy", workers: 48, cpu: "384 vCPU", cpuFree: 65, memory: "768 GiB", memoryFree: 61, jobs: 21, report: "May 22, 2025 10:24:30 AM" },
  { name: "ap-southeast-1", region: "🇸🇬 Asia Pacific (Singapore)", status: "Offline", workers: 0, cpu: "0 vCPU", cpuFree: 0, memory: "0 GiB", memoryFree: 0, jobs: 0, report: "May 22, 2025 09:51:09 AM" },
] as const;

const viewFromHash = (): View => {
  const value = window.location.hash.replace("#/", "") as View;
  return ["jobs", "job-detail", "create", "clusters", "cluster-detail", "workers", "history", "settings"].includes(value)
    ? value
    : "jobs";
};

function navigate(view: View) {
  window.location.hash = `/${view}`;
}

function fetchJobs(): Promise<Job[]> {
  return fetch("/api/jobs")
    .then(async (response) => {
      if (!response.ok) return demoJobs;
      const rows = await response.json();
      if (!Array.isArray(rows) || rows.length === 0) return demoJobs;
      return rows.map((row: Record<string, unknown>, index: number) => ({
        ...demoJobs[index % demoJobs.length],
        id: String(row.id ?? demoJobs[index % demoJobs.length].id),
        name: String(row.name ?? demoJobs[index % demoJobs.length].name),
        image: String(row.image ?? demoJobs[index % demoJobs.length].image),
        command: String(row.command ?? demoJobs[index % demoJobs.length].command),
        status: titleCaseStatus(String(row.status ?? "QUEUED")) as JobStatus,
      }));
    })
    .catch(() => demoJobs);
}

function titleCaseStatus(status: string) {
  return status.toLowerCase().replace(/(^|_)(\w)/g, (_, __, letter) => letter.toUpperCase());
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
            <button className={`table-row${index === 0 ? " selected" : ""}`} key={job.id} onClick={() => navigate("job-detail")}>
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
        <TableFooter text={`Showing 1 to ${jobs.length} of 42 jobs`} />
      </section>
    </>
  );
}

function JobDetailPage() {
  const steps = [
    ["Queued", "May 22, 10:24:31 AM", "done"],
    ["Scheduled", "May 22, 10:24:32 AM", "done"],
    ["Running", "May 22, 10:24:33 AM", "current"],
    ["Succeeded", "—", "future"],
  ];
  return (
    <>
      <button className="back-link" onClick={() => navigate("jobs")}><ArrowLeft size={16} />Back to Jobs</button>
      <div className="detail-header">
        <div>
          <div className="title-line"><h1>Example sleep job</h1><StatusBadge status="Running" /></div>
          <p>Job ID: <b>job_8f3a1c2d</b> <Copy size={14} /> <i /> Region: <Region name="eu-west-1" /> <i /> Priority: 0 <i /> Created: May 22, 2025 10:24:31 AM</p>
        </div>
        <div className="page-actions">
          <button className="danger-button"><CircleStop size={17} />Cancel Job</button>
          <button className="secondary-button"><Copy size={17} />Clone</button>
          <button className="secondary-button"><FileText size={17} />Open Logs</button>
          <IconButton label="More actions"><Ellipsis size={19} /></IconButton>
        </div>
      </div>
      <div className="tabs">
        {["Overview", "Configuration", "Resources", "Attempts", "Metrics", "Logs", "Events"].map((tab, index) => <button className={index === 0 ? "active" : ""} key={tab}>{tab}</button>)}
      </div>
      <section className="panel execution-panel">
        <h2>Execution timeline</h2>
        <div className="timeline">
          {steps.map(([label, time, state], index) => (
            <div className={`timeline-step ${state}`} key={label}>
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
            <span>Image</span><b>python:3.10-slim</b><span>Command</span><b>python sleep.py --duration 60</b>
            <span>Region</span><b><Region name="eu-west-1" /></b><span>Priority</span><b>0</b>
            <span>Start time</span><b>May 22, 2025 10:24:33 AM</b><span>Duration</span><b>1m 12s</b>
            <span>Worker</span><b>worker-eu-west-1-7f8d9c</b><span>Labels</span><b><em>example</em> <button>+ Add</button></b>
          </div>
        </section>
        <section className="panel">
          <div className="panel-title"><h2>Attempts</h2><span>2 total</span></div>
          <div className="mini-table">
            <span>Attempt</span><span>Status</span><span>Started</span><span>Duration</span>
            <b>2</b><StatusBadge status="Running" /><span>May 22, 2025 10:24:33 AM</span><span>1m 12s</span>
            <b>1</b><StatusBadge status="Succeeded" /><span>May 22, 2025 10:05:20 AM</span><span>2m 31s</span>
          </div>
          <h3 className="related-title">Related</h3>
          <div className="related-row"><span>Cluster</span><Region name="eu-west-1" /><span>Queue</span><b>default</b></div>
        </section>
      </div>
      <section className="panel log-panel">
        <div className="panel-title"><h2>Log preview</h2><span>Showing last 50 lines <button className="secondary-button">View full logs <ExternalLink size={14} /></button></span></div>
        <pre>{`May 22 10:24:33.123    Job started on worker worker-eu-west-1-7f8d9c
May 22 10:24:33.456    Pulling image python:3.10-slim
May 22 10:24:34.789    Image already present on worker
May 22 10:24:35.012    Executing command: python sleep.py --duration 60
May 22 10:24:35.345    Job is running...`}</pre>
      </section>
    </>
  );
}

function CreateJobPage() {
  const [step, setStep] = useState(2);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    await fetch("/api/jobs", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        name: form.get("name") || "Example sleep job",
        image: form.get("image") || "python:3.11",
        command: form.get("command") || "python sleep.py",
        regionMode: form.get("regionMode") || "PREFER",
        preferredRegion: form.get("preferredRegion") || "eu-central-1",
        requestedCpu: Number(form.get("requestedCpu") || 4),
        requestedMemoryMb: Number(form.get("requestedMemoryMb") || 8192),
        requestedVramMb: Number(form.get("requestedVramMb") || 4096),
        priority: Number(form.get("priority") || 0),
        timeoutSeconds: Number(form.get("timeoutSeconds") || 3600),
        maxRetries: Number(form.get("maxRetries") || 3),
        environment: {},
        tags: {},
      }),
    }).catch(() => undefined);
    navigate("jobs");
  }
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
      <form className="panel create-panel" onSubmit={submit}>
        <div className="section-heading"><h2>{step === 1 ? "Job basics" : step === 2 ? "Resource requirements" : step === 3 ? "Execution behavior" : "Review job"}</h2><p>{step === 2 ? "Define the compute and runtime resources for your job." : "Configure the values used by the scheduler and worker."}</p></div>
        <div className="form-grid">
          {step === 1 ? (
            <>
              <label>Name<input name="name" defaultValue="Example sleep job" /></label>
              <label>Container image<input name="image" defaultValue="python:3.11" /></label>
              <label className="span-2">Command<input name="command" defaultValue="python sleep.py --duration 60" /></label>
            </>
          ) : (
            <>
              <label>CPU vCores<input name="requestedCpu" type="number" defaultValue="4" /><small>Number of virtual CPU cores</small></label>
              <label>Memory (MB)<input name="requestedMemoryMb" type="number" defaultValue="8192" /><small>Amount of RAM in megabytes</small></label>
              <label>VRAM (MB) <i>(optional)</i><input name="requestedVramMb" type="number" defaultValue="4096" /><small>GPU memory in MB (if applicable)</small></label>
              <label>Timeout (Seconds)<input name="timeoutSeconds" type="number" defaultValue="3600" /><small>Maximum time before job times out</small></label>
              <label>Priority<select name="priority" defaultValue="0"><option value="0">Normal</option><option value="1">High</option></select><small>Higher priority jobs are scheduled first</small></label>
              <label>Max Retries<input name="maxRetries" type="number" defaultValue="3" /><small>Number of times to retry on failure</small></label>
              <label>Region Mode<select name="regionMode" defaultValue="PREFER"><option value="ANY">Any</option><option value="PREFER">Preferred</option><option value="REQUIRE">Required</option></select><small>How strictly to use the preferred region</small></label>
              <label>Preferred Region<select name="preferredRegion" defaultValue="eu-central-1"><option>eu-central-1</option><option>eu-west-1</option><option>us-east-1</option></select><small>Preferred region for execution</small></label>
            </>
          )}
        </div>
        <button type="button" className="advanced-row"><Settings size={18} /><span><strong>Advanced settings (optional)</strong><small>Fine-tune environment, storage, and networking options</small></span><ChevronDown size={17} /></button>
        <div className="form-actions">
          <button type="button" className="secondary-button" onClick={() => setStep(Math.max(1, step - 1))}><ArrowLeft size={16} />Back</button>
          <span />
          <button type="button" className="secondary-button"><Save size={16} />Save draft</button>
          {step < 4 ? <button type="button" className="primary-button" onClick={() => setStep(step + 1)}>Next <ArrowRight size={17} /></button> : <button className="primary-button">Submit Job <ArrowRight size={17} /></button>}
        </div>
      </form>
    </>
  );
}

function ClustersPage() {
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
            <button className="table-row" key={cluster.name} onClick={() => navigate("cluster-detail")}>
              <span><EmptyCheckbox /></span>
              <span className="name-cell"><span className="resource-icon"><Server size={19} /></span><span><strong>{cluster.name}</strong><small>{cluster.name}</small></span></span>
              <span>{cluster.region}</span><span><StatusBadge status={cluster.status} /></span><span>{cluster.workers}</span>
              <span className="capacity-cell"><b>{cluster.cpu}</b><small>{cluster.cpuFree}% available</small><ProgressBar value={cluster.cpuFree} warning={cluster.status === "Degraded"} /></span>
              <span className="capacity-cell"><b>{cluster.memory}</b><small>{cluster.memoryFree}% available</small><ProgressBar value={cluster.memoryFree} warning={cluster.status === "Degraded"} /></span>
              <span>{cluster.jobs}</span><span>{cluster.report}</span><span><Ellipsis size={18} /></span>
            </button>
          ))}
        </div>
        <TableFooter text="Showing 1 to 4 of 4 clusters" />
      </section>
    </>
  );
}

function ClusterDetailPage() {
  return (
    <>
      <button className="back-link" onClick={() => navigate("clusters")}><ArrowLeft size={16} />Back to Clusters</button>
      <div className="detail-header">
        <div><div className="title-line"><h1>eu-central-1</h1><StatusBadge status="Healthy" /></div><p>Region: eu-central-1 <i /> Workers: 8 <i /> Created May 1, 2025 10:12 AM</p></div>
        <div className="page-actions"><button className="secondary-button"><Users size={17} />Drain Cluster</button><button className="secondary-button"><Gauge size={17} />View Workers</button><IconButton label="More actions"><Ellipsis size={19} /></IconButton></div>
      </div>
      <div className="tabs">{["Overview", "Workers", "Capacity", "Recent Jobs", "Events"].map((tab, index) => <button className={index === 0 ? "active" : ""} key={tab}>{tab}</button>)}</div>
      <div className="two-column cluster-overview">
        <section className="panel capacity-panel">
          <h2>Capacity</h2>
          <div className="capacity-metric"><Cpu size={24} /><span><b>CPU</b><ProgressBar value={62} /><small>49.6 / 80 vCPU</small></span><strong>62% used</strong></div>
          <div className="capacity-metric"><HardDrive size={24} /><span><b>Memory</b><ProgressBar value={58} /><small>94.3 / 162 GiB</small></span><strong>58% used</strong></div>
          <div className="capacity-report"><Clock3 size={16} />Last capacity report <span>May 22, 2025 10:05:20 AM</span></div>
        </section>
        <section className="panel worker-health">
          <div className="panel-title"><h2>Worker health</h2><FilterControl>All workers</FilterControl></div>
          <div className="health-content">
            <div className="health-list"><span><i className="green" />Healthy <b>6</b><em>75%</em></span><span><i className="amber" />Degraded <b>1</b><em>12.5%</em></span><span><i className="red" />Unhealthy <b>0</b><em>0%</em></span><span><i className="gray" />Unknown <b>1</b><em>12.5%</em></span></div>
            <div className="donut"><strong>8</strong><span>Total</span></div>
          </div>
          <div className="normal-banner"><CheckCircle2 size={17} />Cluster is operating normally</div>
        </section>
        <section className="panel"><div className="panel-title"><h2>Recent jobs</h2><button className="text-button">View all jobs <ArrowRight size={15} /></button></div><CompactJobs /></section>
        <section className="panel"><div className="panel-title"><h2>Workers</h2><button className="text-button">View all workers <ArrowRight size={15} /></button></div><div className="mini-table worker-mini"><span>Worker</span><span>Status</span><span>CPU</span><span>Memory</span>{workers.slice(0, 5).map((worker) => <Fragment key={worker.id}><b>{worker.name}</b><StatusBadge status={worker.status} /><span>{worker.cpu}%</span><span>{worker.memory}%</span></Fragment>)}</div></section>
      </div>
    </>
  );
}

function CompactJobs() {
  return <div className="mini-table compact-jobs"><span>Name</span><span>Status</span><span>Region</span><span>Duration</span>{demoJobs.slice(3, 8).map((job) => <Fragment key={job.id}><b>{job.name}<small>{job.id}</small></b><StatusBadge status={job.status} /><Region name="eu-central-1" /><span>{job.duration}</span></Fragment>)}</div>;
}

function WorkersPage() {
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
              <span className="capacity-cell"><b>{worker.cpu}%</b><ProgressBar value={worker.cpu} warning={worker.status === "Degraded"} /></span>
              <span className="capacity-cell"><b>{worker.memory}%</b><ProgressBar value={worker.memory} warning={worker.status === "Degraded"} /></span>
              <span>{worker.runningJobs}</span><span>May 22, 2025 10:24:31 AM<small>{worker.heartbeat}</small></span><span><Ellipsis size={18} /></span>
            </div>
          ))}
        </div>
        <TableFooter text="Showing 1 to 8 of 27 workers" />
      </section>
    </>
  );
}

function HistoryPage() {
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
            {demoJobs.map((job, index) => (
              <button className={`table-row${index === 0 ? " selected" : ""}`} key={job.id} onClick={() => setDrawerOpen(true)}>
                <span><EmptyCheckbox /></span><span className="name-cell"><JobTypeIcon type={job.type} /><span><strong>{job.name}</strong><small>{job.id}</small></span></span>
                <span><StatusBadge status={job.status === "Running" || job.status === "Queued" ? "Succeeded" : job.status} /></span><Region name={job.region} /><span>{job.created}</span><span>May 22, 10:26:43 AM</span><span>{job.duration}</span><span>1</span><span>alice@pulsegrid.dev</span>
              </button>
            ))}
          </div>
          <TableFooter text="Showing 1 to 8 of 128 jobs" />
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
  const { data: jobs = demoJobs } = useQuery({ queryKey: ["jobs"], queryFn: fetchJobs });
  const [view, setView] = useState<View>(viewFromHash);
  const [wsStatus, setWsStatus] = useState("connected");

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
      socket.onclose = () => setWsStatus("connected");
      socket.onerror = () => setWsStatus("connected");
    } catch {
      setWsStatus("connected");
    }
    return () => socket?.close();
  }, []);

  const content = useMemo(() => {
    switch (view) {
      case "job-detail": return <JobDetailPage />;
      case "create": return <CreateJobPage />;
      case "clusters": return <ClustersPage />;
      case "cluster-detail": return <ClusterDetailPage />;
      case "workers": return <WorkersPage />;
      case "history": return <HistoryPage />;
      case "settings": return <SettingsPage />;
      default: return <JobsPage jobs={jobs.length ? jobs : demoJobs} />;
    }
  }, [jobs, view]);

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
