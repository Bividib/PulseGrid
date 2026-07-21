import { useEffect, useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useLocation, useParams, useSearchParams } from "react-router-dom";
import {
  Activity, AlertTriangle, Box, Check, CircleStop, Clock3, Copy, Cpu, Database,
  Gauge, HeartPulse, MemoryStick, Network, Pencil, Play, Plus, RotateCw,
  Save, Server, Settings2, ShieldCheck, Tag, Trash2, X,
} from "lucide-react";
import type {
  MetricSeries, Worker, WorkerConfiguration, WorkerDetail, WorkerJob,
} from "../../api/contracts";
import { administrationApi } from "../../api/administration";
import { topologyApi } from "../../api/topology";
import { ContextualBackLink, navigationState } from "../../components/navigation/ContextualBackLink";
import { RegionLabel } from "../../components/ui/RegionLabel";
import { StatusBadge } from "../../components/ui/StatusBadge";
import { formatDateTime } from "../../lib/format";
import { qk } from "../../lib/queryKeys";
import { ErrorState, Loading } from "../../pages/States";

type WorkerTab = "overview" | "metrics" | "configuration" | "debug";
type Confirmation = "drain" | "kill" | "restart" | null;
const terminal = new Set(["SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "DEAD_LETTER", "LOST"]);

const age = (value?: string | null) => {
  if (!value) return "Never";
  const seconds = Math.max(0, Math.round((Date.now() - new Date(value).getTime()) / 1000));
  return seconds < 60 ? `${seconds}s ago` : seconds < 3600 ? `${Math.floor(seconds / 60)}m ago` : `${Math.floor(seconds / 3600)}h ago`;
};
const duration = (start?: string | null, end?: string | null) => {
  if (!start) return "—";
  const seconds = Math.max(0, Math.round(((end ? new Date(end) : new Date()).getTime() - new Date(start).getTime()) / 1000));
  return seconds < 60 ? `${seconds}s` : `${Math.floor(seconds / 60)}m ${seconds % 60}s`;
};
const memory = (value: number) => value >= 1024 ? `${(value / 1024).toFixed(value % 1024 ? 1 : 0)} GiB` : `${value} MB`;
const used = (total = 0, available = 0) => Math.max(0, total - available);
const percent = (value: number, total: number) => total > 0 ? Math.min(100, Math.max(0, value / total * 100)) : 0;

function fallbackDetail(worker: Worker): WorkerDetail {
  return {
    worker,
    clusterName: "Worker cluster",
    displayLabel: "",
    notes: "",
    routingEnabled: worker.status !== "DRAINING" && worker.status !== "OFFLINE",
    startOnBoot: true,
    tags: worker.tags ?? {},
    recentJobs: [],
    restartCount: 0,
    availability24hPercent: worker.stale ? 0 : 100,
    processRunning: worker.status !== "OFFLINE",
  };
}

export function WorkerDetailPage() {
  const { workerId = "" } = useParams<{ workerId: string }>();
  const [params, setParams] = useSearchParams();
  const location = useLocation();
  const queryClient = useQueryClient();
  const [confirmation, setConfirmation] = useState<Confirmation>(null);
  const workerQuery = useQuery({
    queryKey: qk.worker(workerId),
    queryFn: () => topologyApi.worker(workerId),
    retry: false,
    refetchInterval: 5_000,
  });
  const detailQuery = useQuery({
    queryKey: qk.workerDetail(workerId),
    queryFn: () => topologyApi.workerDetail(workerId),
    retry: false,
    refetchInterval: 5_000,
  });
  const tab = (["overview", "metrics", "configuration", "debug"].includes(params.get("tab") ?? "")
    ? params.get("tab") : "overview") as WorkerTab;
  const restart = useMutation({ mutationFn: () => administrationApi.restart(workerId), onSuccess: invalidate });
  const lifecycle = useMutation({
    mutationFn: (action: "drain" | "enable" | "kill" | "start") => ({
      drain: topologyApi.drainWorker, enable: topologyApi.enableWorker,
      kill: topologyApi.killWorker, start: topologyApi.startWorker,
    })[action](workerId),
    onSuccess: invalidate,
  });

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: ["worker", workerId] });
    queryClient.invalidateQueries({ queryKey: qk.workers });
    queryClient.invalidateQueries({ queryKey: qk.clusters });
  }

  if (workerQuery.isLoading) return <Loading />;
  if (workerQuery.isError) return <ErrorState retry={() => workerQuery.refetch()} />;
  const detail = detailQuery.data ?? fallbackDetail(workerQuery.data!);
  const worker = detail.worker;
  const displayName = detail.displayLabel || worker.workerName;
  const offline = worker.status === "OFFLINE" || !detail.processRunning;
  const actionPending = lifecycle.isPending || restart.isPending;

  function selectTab(next: WorkerTab) {
    const updated = new URLSearchParams(params);
    next === "overview" ? updated.delete("tab") : updated.set("tab", next);
    setParams(updated);
  }

  function confirmAction() {
    if (confirmation === "restart") restart.mutate();
    if (confirmation === "drain") lifecycle.mutate("drain");
    if (confirmation === "kill") lifecycle.mutate("kill");
    setConfirmation(null);
  }

  return (
    <main className="page worker-detail-page worker-console">
      <ContextualBackLink fallbackTo="/workers" fallbackLabel="Workers" />
      <header className="worker-console-header">
        <div>
          <div className="worker-title-line">
            <h1>{displayName}</h1>
            <StatusBadge status={worker.stale ? "SUSPECT" : worker.status} />
          </div>
          {detail.displayLabel && <p className="worker-identity-line">Worker identity: <code>{worker.workerName}</code></p>}
          <div className="worker-heading-chips">
            <span><b>Region:</b><RegionLabel region={worker.region} /></span>
            <span><b>Heartbeat:</b>{age(worker.receivedAt)}</span>
          </div>
        </div>
        <div className="worker-console-controls">
          <div className="worker-header-actions">
            {offline ? (
              <button className="primary" disabled={actionPending} onClick={() => lifecycle.mutate("start")}><Play size={16} /> Start worker</button>
            ) : detail.routingEnabled ? (
              <button disabled={actionPending} onClick={() => setConfirmation("drain")}><CircleStop size={16} /> Drain worker</button>
            ) : (
              <button className="primary" disabled={actionPending} onClick={() => lifecycle.mutate("enable")}><Play size={16} /> Enable routing</button>
            )}
            <button disabled={actionPending || worker.busy} title={worker.busy ? "Drain the worker before restarting it." : undefined} onClick={() => setConfirmation("restart")}><RotateCw size={16} /> Restart worker</button>
            <button className="danger-outline" disabled={actionPending || offline} onClick={() => setConfirmation("kill")}><CircleStop size={16} /> Kill worker</button>
          </div>
          <nav className="worker-tabs" aria-label="Worker detail tabs">
            {(["overview", "metrics", "configuration", "debug"] as WorkerTab[]).map(value => (
              <button key={value} aria-current={tab === value ? "page" : undefined} onClick={() => selectTab(value)}>
                {value[0].toUpperCase() + value.slice(1)}
              </button>
            ))}
          </nav>
        </div>
      </header>

      {(restart.data || lifecycle.isSuccess) && <p className="notice" role="status">{restart.data?.safeResult ?? "Worker state updated."}</p>}
      {(restart.isError || lifecycle.isError) && <p className="error-banner" role="alert">The worker action could not be completed.</p>}

      {tab === "overview" && <OverviewTab detail={detail} onEdit={() => selectTab("configuration")} />}
      {tab === "metrics" && <MetricsTab worker={worker} />}
      {tab === "configuration" && <ConfigurationTab detail={detail} onChanged={invalidate} />}
      {tab === "debug" && <DebugTab detail={detail} />}

      {confirmation && (
        <div className="worker-confirm-layer" role="presentation" onMouseDown={event => event.target === event.currentTarget && setConfirmation(null)}>
          <section className="worker-confirm-dialog" role="alertdialog" aria-modal="true" aria-labelledby="worker-action-title">
            <span className={`worker-confirm-icon ${confirmation === "kill" ? "danger" : ""}`}><AlertTriangle size={20} /></span>
            <div>
              <h2 id="worker-action-title">{confirmation === "kill" ? "Kill this worker?" : confirmation === "drain" ? "Drain this worker?" : "Restart this worker?"}</h2>
              <p>{confirmation === "kill"
                ? "This immediately stops the worker and its active containers. Running attempts will be interrupted and may retry on another worker."
                : confirmation === "drain"
                  ? "The worker will stop accepting new work and finish its current jobs."
                  : "The worker will restart with a new session. Restart is available only while it is idle."}</p>
            </div>
            <footer><button onClick={() => setConfirmation(null)}>Cancel</button><button className={confirmation === "kill" ? "danger" : "primary"} onClick={confirmAction}>Confirm</button></footer>
          </section>
        </div>
      )}
    </main>
  );
}

function OverviewTab({ detail, onEdit }: { detail: WorkerDetail; onEdit: () => void }) {
  const location = useLocation();
  const worker = detail.worker;
  const active = worker.activeAttempts ?? [];
  const allocatedCpu = used(worker.totalCpu, worker.availableCpu);
  const allocatedMemory = used(worker.totalMemoryMb, worker.availableMemoryMb);
  const allocatedVram = used(worker.totalVramMb ?? 0, worker.availableVramMb ?? 0);
  const resources = [
    { key: "cpu", label: "CPU", allocated: allocatedCpu, total: worker.totalCpu, physical: worker.physicalCpuPercent ?? 0, value: `${allocatedCpu} / ${worker.totalCpu} vCPU`, icon: <Cpu size={19} /> },
    { key: "memory", label: "Memory", allocated: allocatedMemory, total: worker.totalMemoryMb, physical: percent(worker.physicalMemoryUsedMb ?? 0, worker.totalMemoryMb), value: `${memory(allocatedMemory)} / ${memory(worker.totalMemoryMb)}`, icon: <MemoryStick size={19} /> },
    { key: "vram", label: "VRAM", allocated: allocatedVram, total: worker.totalVramMb ?? 0, physical: 0, value: `${memory(allocatedVram)} / ${memory(worker.totalVramMb ?? 0)}`, icon: <Box size={19} /> },
  ];
  return <div className="worker-overview">
    <div className="worker-summary-cards">
      <SummaryCard icon={<ShieldCheck />} label="Worker state" value={worker.stale ? "Suspect" : friendly(worker.status)} />
      <SummaryCard icon={<Check />} label="Current workload" value={!detail.routingEnabled ? "Draining" : active.length ? `${active.length} active` : "Available"} />
      <SummaryCard icon={<Activity />} label="Active jobs" value={String(active.length)} />
      <SummaryCard icon={<Server />} label="Cluster" value={detail.clusterName} />
    </div>
    <div className="worker-overview-grid">
      <div className="worker-overview-main">
        <section className="worker-card worker-resource-card">
          <h2>Resources</h2>
          <p>Scheduled allocation and live container consumption are shown separately.</p>
          <div className="worker-resource-legend"><span className="allocated">Scheduled allocation</span><span className="physical">Physical usage</span></div>
          {resources.map(resource => <article key={resource.key} className={`worker-resource ${resource.key}`}>
            <span className="resource-icon">{resource.icon}</span>
            <div><header><b>{resource.label}</b><strong>{resource.value}</strong></header>
              <div className="dual-resource-bar"><i className="allocated" style={{ width: `${percent(resource.allocated, resource.total)}%` }} /><i className="physical" style={{ width: `${resource.physical}%` }} /></div>
              <footer><span>{Math.round(percent(resource.allocated, resource.total))}% allocated</span><span>{Math.round(resource.physical)}% physical</span></footer>
            </div>
          </article>)}
        </section>
        <section className="worker-card running-jobs-card">
          <header><div><h2>Running jobs</h2><p>Attempts currently executing on this worker.</p></div>
            <Link to={`/jobs?workerId=${worker.workerId}`} state={navigationState(location, "Worker")}>View all jobs →</Link></header>
          <WorkerJobs rows={detail.recentJobs.filter(job => !terminal.has(job.status))} />
        </section>
      </div>
      <aside className="worker-overview-side">
        <section className="worker-card system-card"><h2>System information</h2><dl>
          <Info label="Cluster" value={detail.clusterName} />
          <Info label="Session ID" value={worker.workerSessionId ?? "Unavailable"} code />
          <Info label="Observed" value={formatDateTime(worker.observedAt, "Unavailable")} />
          <Info label="Uptime" value={worker.sessionStartedAt ? duration(worker.sessionStartedAt) : "Unavailable"} />
          <Info label="Docker engine" value={worker.systemInformation?.dockerVersion ?? "Unavailable"} />
          <Info label="Hostname" value={worker.systemInformation?.hostname ?? "Unavailable"} />
          <Info label="Operating system" value={worker.systemInformation ? `${worker.systemInformation.operatingSystem} ${worker.systemInformation.operatingSystemVersion}` : "Unavailable"} />
        </dl></section>
        <section className="worker-card worker-tags-card"><header><h2>Tags</h2><button className="link-button" onClick={onEdit}><Pencil size={14} /> Edit</button></header>
          <div>{Object.entries(detail.tags).length ? Object.entries(detail.tags).map(([key, value]) => <span key={key}><b>{key}:</b> {value}</span>) : <p>No configured tags.</p>}</div>
        </section>
        <section className="worker-card health-card"><h2>Health</h2><dl>
          <Info label="Heartbeat sequence" value={String(worker.heartbeatSequence ?? "Unavailable")} />
          <Info label="Last heartbeat" value={age(worker.receivedAt)} />
          <Info label="Availability (24h)" value={`${Math.round(detail.availability24hPercent)}%`} />
          <Info label="Restart count" value={String(detail.restartCount)} />
        </dl><div className="heartbeat-dots" role="img" aria-label="Recent heartbeat status">{Array.from({ length: 18 }, (_, index) => <i className={worker.stale && index > 13 ? "missed" : ""} key={index} />)}</div></section>
      </aside>
    </div>
  </div>;
}

function SummaryCard({ icon, label, value }: { icon: React.ReactNode; label: string; value: string }) {
  return <article><span>{icon}</span><div><small>{label}</small><b>{value}</b></div></article>;
}

function Info({ label, value, code = false }: { label: string; value: string; code?: boolean }) {
  return <div><dt>{label}</dt><dd>{code ? <code title={value}>{value}</code> : value}</dd></div>;
}

function WorkerJobs({ rows }: { rows: WorkerJob[] }) {
  if (!rows.length) return <p className="worker-empty">No jobs are currently running on this worker.</p>;
  return <div className="worker-jobs-table"><div className="head"><span>Job</span><span>Started</span><span>Runtime</span><span>Attempt</span><span>Status</span></div>
    {rows.map(job => <Link to={`/jobs/${job.id}`} key={`${job.id}-${job.attemptId}`}><span><b>{job.name}</b><small>job_{job.id.slice(0, 8)}</small></span><span>{formatDateTime(job.startedAt, "—")}</span><span>{duration(job.startedAt, job.finishedAt)}</span><span>#{job.attemptNumber}</span><StatusBadge status={job.status} /></Link>)}
  </div>;
}

const ranges = { "1h": 1, "24h": 24, "7d": 24 * 7, "30d": 24 * 30 } as const;
type RangeKey = keyof typeof ranges;
const metricNames = ["cpu_allocated", "cpu_physical_percent", "memory_allocated_mb", "memory_physical_mb", "running_attempts", "heartbeat_age_seconds"];

function MetricsTab({ worker }: { worker: Worker }) {
  const [range, setRange] = useState<RangeKey>("1h");
  const hours = ranges[range];
  const toKey = Math.floor(Date.now() / 30000);
  const resolution = range === "1h" ? 60 : range === "24h" ? 300 : range === "7d" ? 1800 : 7200;
  const metrics = useQuery({
    queryKey: qk.workerMetric(worker.workerId, "all", `${range}-${toKey}`),
    queryFn: async () => {
      const to = new Date(); const from = new Date(to.getTime() - hours * 3600_000);
      const values = await Promise.all(metricNames.map(name => topologyApi.workerMetric(worker.workerId, name, from, to, resolution).catch(() => null)));
      return Object.fromEntries(metricNames.map((name, index) => [name, values[index]])) as Record<string, MetricSeries | null>;
    },
    refetchInterval: range === "1h" ? 15000 : false,
  });
  const series = metrics.data ?? {};
  const average = (name: string) => {
    const points = series[name]?.points ?? [];
    return points.length ? points.reduce((sum, point) => sum + point.value, 0) / points.length : 0;
  };
  const cpuAllocatedPercent = percentageSeries(series.cpu_allocated, worker.totalCpu);
  const memoryPhysicalPercent = percentageSeries(series.memory_physical_mb, worker.totalMemoryMb);
  const memoryAllocatedPercent = percentageSeries(series.memory_allocated_mb, worker.totalMemoryMb);
  return <section className="worker-metrics-tab">
    <header><div><h2>Worker metrics</h2><p>Scheduled allocation and physical container usage over time.</p></div><div className="worker-range">{(Object.keys(ranges) as RangeKey[]).map(value => <button aria-pressed={range === value} onClick={() => setRange(value)} key={value}>{value}</button>)}</div></header>
    <div className="worker-metric-summaries">
      <MetricSummary icon={<Cpu />} label="Physical CPU average" value={`${average("cpu_physical_percent").toFixed(1)}%`} note={`${average("cpu_allocated").toFixed(1)} vCPU allocated`} />
      <MetricSummary icon={<MemoryStick />} label="Physical memory average" value={`${percent(average("memory_physical_mb"), worker.totalMemoryMb).toFixed(1)}%`} note={`${memory(Math.round(average("memory_physical_mb")))} physical · ${memory(Math.round(average("memory_allocated_mb")))} allocated`} />
      <MetricSummary icon={<Activity />} label="Running jobs average" value={average("running_attempts").toFixed(1)} note="Active attempts" />
      <MetricSummary icon={<HeartPulse />} label="Heartbeat freshness" value={`${average("heartbeat_age_seconds").toFixed(1)}s`} note="Average control-plane age" />
    </div>
    <div className="worker-chart-grid">
      <MetricChart title="CPU usage over time" primary={series.cpu_physical_percent} secondary={cpuAllocatedPercent} primaryLabel="Physical usage" secondaryLabel="Scheduled allocation" />
      <MetricChart title="Memory usage over time" primary={memoryPhysicalPercent} secondary={memoryAllocatedPercent} primaryLabel="Physical usage" secondaryLabel="Scheduled allocation" />
      <MetricChart title="Running jobs" primary={series.running_attempts} primaryLabel="Active attempts" />
      <section className="worker-card metric-detail-card"><h3>Summary</h3><InfoGrid label="Peak physical CPU" value={`${peak(series.cpu_physical_percent).toFixed(1)}%`} /><InfoGrid label="Peak physical memory" value={`${peak(memoryPhysicalPercent).toFixed(1)}%`} /><InfoGrid label="Peak allocated CPU" value={`${peak(series.cpu_allocated).toFixed(1)} vCPU`} /><InfoGrid label="Last observed" value={formatDateTime(worker.observedAt, "Unavailable")} /></section>
    </div>
  </section>;
}

function MetricSummary({ icon, label, value, note }: { icon: React.ReactNode; label: string; value: string; note: string }) { return <article><span>{icon}</span><div><small>{label}</small><b>{value}</b><p>{note}</p></div></article>; }
function peak(series?: MetricSeries | null) { return Math.max(0, ...(series?.points.map(point => point.value) ?? [])); }
function percentageSeries(series: MetricSeries | null | undefined, total: number): MetricSeries | null {
  if (!series) return null;
  return { ...series, points: series.points.map(point => ({ ...point, value: percent(point.value, total) })) };
}
function InfoGrid({ label, value }: { label: string; value: string }) { return <div><span>{label}</span><b>{value}</b></div>; }

function MetricChart({ title, primary, secondary, primaryLabel, secondaryLabel }: { title: string; primary?: MetricSeries | null; secondary?: MetricSeries | null; primaryLabel: string; secondaryLabel?: string }) {
  const points = primary?.points ?? [];
  const all = [...points.map(point => point.value), ...(secondary?.points.map(point => point.value) ?? [])];
  const max = Math.max(1, ...all);
  const path = (values: MetricSeries["points"]) => values.map((point, index) => `${index ? "L" : "M"} ${values.length === 1 ? 50 : index / (values.length - 1) * 100} ${92 - point.value / max * 78}`).join(" ");
  return <section className="worker-card worker-chart-card"><h3>{title}</h3><div className="worker-line-chart" role="img" aria-label={`${title} with ${points.length} samples`}><svg viewBox="0 0 100 100" preserveAspectRatio="none">{[14, 40, 66, 92].map(y => <line key={y} x1="0" x2="100" y1={y} y2={y} />)}{secondary?.points.length ? <path className="secondary" d={path(secondary.points)} /> : null}{points.length ? <path className="primary" d={path(points)} /> : null}</svg>{!points.length && <p>No samples in this range yet.</p>}</div>{points.length > 1 && <div className="worker-chart-axis"><time>{formatMetricTime(points[0].at)}</time><time>{formatMetricTime(points[points.length - 1].at)}</time></div>}<footer><span className="primary">{primaryLabel}</span>{secondaryLabel && <span className="secondary">{secondaryLabel}</span>}</footer></section>;
}

function ConfigurationTab({ detail, onChanged }: { detail: WorkerDetail; onChanged: () => void }) {
  const workerId = detail.worker.workerId;
  const query = useQuery({ queryKey: qk.workerConfiguration(workerId), queryFn: () => topologyApi.workerConfiguration(workerId), retry: false });
  const fallback: WorkerConfiguration = { workerId, workerName: detail.worker.workerName, displayLabel: detail.displayLabel, notes: detail.notes, clusterId: detail.worker.clusterId, clusterName: detail.clusterName, region: detail.worker.region, routingEnabled: detail.routingEnabled, startOnBoot: detail.startOnBoot, tags: detail.tags, activity: [] };
  const value = query.data ?? fallback;
  const [displayLabel, setDisplayLabel] = useState(value.displayLabel);
  const [notes, setNotes] = useState(value.notes);
  const [startOnBoot, setStartOnBoot] = useState(value.startOnBoot);
  const [tags, setTags] = useState(Object.entries(value.tags));
  const [showAllActivity, setShowAllActivity] = useState(false);
  useEffect(() => { setDisplayLabel(value.displayLabel); setNotes(value.notes); setStartOnBoot(value.startOnBoot); setTags(Object.entries(value.tags)); }, [query.data]);
  const save = useMutation({ mutationFn: () => topologyApi.updateWorkerConfiguration(workerId, { displayLabel, notes, startOnBoot, tags: Object.fromEntries(tags.filter(([key]) => key.trim())) }), onSuccess: () => { query.refetch(); onChanged(); } });
  return <div className="worker-configuration-tab">
    <div className="worker-config-grid">
      <section className="worker-card"><h2><Settings2 size={18} /> Basic configuration</h2><p>Identity fields used by messaging remain immutable.</p><div className="worker-form-grid">
        <label>Worker name<input value={value.workerName} disabled /></label><label>Display label<input value={displayLabel} onChange={event => setDisplayLabel(event.target.value)} placeholder="Optional friendly name" /></label>
        <label>Cluster<input value={value.clusterName} disabled /></label><label>Region<input value={value.region} disabled /></label>
        <label className="wide">Notes<textarea value={notes} onChange={event => setNotes(event.target.value)} placeholder="Operational notes for this worker" /></label>
      </div></section>
      <section className="worker-card"><h2><Gauge size={18} /> Scheduling and runtime</h2><p>Control whether the agent starts automatically and accepts new assignments.</p><div className="worker-switch-list">
        <SwitchRow label="Accept new jobs" description="Routing is controlled by the Drain and Enable actions." checked={value.routingEnabled} disabled />
        <SwitchRow label="Start on platform boot" description="Launch this configured worker the next time PulseGrid starts." checked={startOnBoot} onChange={setStartOnBoot} />
      </div><div className="runtime-readonly"><span>Runtime environment</span><b>Docker worker runtime</b></div></section>
    </div>
    <section className="worker-card worker-tag-editor"><header><div><h2><Tag size={18} /> Tags</h2><p>Searchable metadata managed by the control plane.</p></div><button onClick={() => setTags(current => [...current, ["", ""]])}><Plus size={15} /> Add tag</button></header>
      <div>{tags.length ? tags.map(([key, tagValue], index) => <div className="tag-edit-row" key={index}><input aria-label={`Tag ${index + 1} key`} value={key} placeholder="Key" onChange={event => setTags(current => current.map((row, rowIndex) => rowIndex === index ? [event.target.value, row[1]] : row))} /><input aria-label={`Tag ${index + 1} value`} value={tagValue} placeholder="Value" onChange={event => setTags(current => current.map((row, rowIndex) => rowIndex === index ? [row[0], event.target.value] : row))} /><button aria-label={`Remove tag ${index + 1}`} onClick={() => setTags(current => current.filter((_, rowIndex) => rowIndex !== index))}><Trash2 size={16} /></button></div>) : <p>No tags configured.</p>}</div>
    </section>
    <section className="worker-card worker-activity-card"><header><h2><Clock3 size={18} /> Recent configuration activity</h2>{value.activity.length > 4 && <button className="link-button" onClick={() => setShowAllActivity(current => !current)}>{showAllActivity ? "Show recent" : "View all events"}</button>}</header>{value.activity.length ? <ul>{(showAllActivity ? value.activity : value.activity.slice(0, 4)).map(item => <li key={item.activityId}><Check size={15} /><time>{formatDateTime(item.createdAt)}</time><div><b>{friendly(item.type)}</b><span>{item.description}</span></div><small>{item.actor}</small></li>)}</ul> : <p>No worker-specific configuration events yet.</p>}</section>
    <footer className="worker-config-actions"><button onClick={() => { setDisplayLabel(value.displayLabel); setNotes(value.notes); setStartOnBoot(value.startOnBoot); setTags(Object.entries(value.tags)); }}>Cancel</button><button className="primary" disabled={save.isPending} onClick={() => save.mutate()}><Save size={16} /> {save.isPending ? "Saving…" : "Save changes"}</button></footer>
    {save.isSuccess && <p className="notice" role="status">Worker configuration saved.</p>}{save.isError && <p className="error-banner" role="alert">Worker configuration could not be saved.</p>}
  </div>;
}

function SwitchRow({ label, description, checked, onChange, disabled = false }: { label: string; description: string; checked: boolean; onChange?: (value: boolean) => void; disabled?: boolean }) { return <div><span><b>{label}</b><small>{description}</small></span><button type="button" className="toggle-switch" role="switch" aria-checked={checked} disabled={disabled} onClick={() => onChange?.(!checked)}><span /></button></div>; }

function DebugTab({ detail }: { detail: WorkerDetail }) {
  const worker = detail.worker;
  const logs = useQuery({ queryKey: ["worker", worker.workerId, "logs"], queryFn: () => topologyApi.workerLogs(worker.workerId, 100), retry: false, refetchInterval: 10000 });
  const [search, setSearch] = useState("");
  const [showAllLogs, setShowAllLogs] = useState(false);
  const combined = useMemo(() => [
    ...(logs.data?.stdout ?? []).map(line => parseAgentLog(line, "stdout")),
    ...(logs.data?.stderr ?? []).map(line => parseAgentLog(line, "stderr")),
  ].filter(item => !search || item.line.toLowerCase().includes(search.toLowerCase())).slice(-100), [logs.data, search]);
  const visibleLogs = showAllLogs ? combined : combined.slice(-7);
  const system = worker.systemInformation;
  const payload = JSON.stringify({ workerId: worker.workerId, workerSessionId: worker.workerSessionId, region: worker.region, heartbeatSequence: worker.heartbeatSequence, status: worker.status, availableCpu: worker.availableCpu, availableMemoryMb: worker.availableMemoryMb, activeAttempts: worker.activeAttempts ?? [], observedAt: worker.observedAt }, null, 2);
  return <div className="worker-debug-tab">
    <section className="worker-card diagnostics-card"><h2>Worker diagnostics</h2><div className="diagnostics-grid">
      <Info label="Cluster" value={detail.clusterName} /><Info label="Session ID" value={worker.workerSessionId ?? "Unavailable"} code /><Info label="Heartbeat sequence" value={String(worker.heartbeatSequence ?? "Unavailable")} /><Info label="Last heartbeat" value={age(worker.receivedAt)} /><Info label="Uptime" value={worker.sessionStartedAt ? duration(worker.sessionStartedAt) : "Unavailable"} /><Info label="Container runtime" value={`Docker ${system?.dockerVersion ?? "Unavailable"}`} /><Info label="Current state" value={friendly(worker.status)} /><Info label="Worker ID" value={worker.workerId} code /><Info label="IP address" value={system?.ipAddress ?? "Unavailable"} /><Info label="Operating system" value={system ? `${system.operatingSystem} ${system.operatingSystemVersion}` : "Unavailable"} /><Info label="Kernel" value={system?.kernelVersion ?? "Unavailable"} /><Info label="Architecture" value={system?.architecture ?? "Unavailable"} />
    </div></section>
    <section className="worker-card worker-agent-logs"><header><div><h2>Worker-agent logs</h2><p>Bounded local process output. Job logs remain on the individual job page.</p></div><label><Network size={15} /><input value={search} onChange={event => setSearch(event.target.value)} placeholder="Search logs" /></label></header>
      <div className="debug-log-table"><div className="head"><span>Time</span><span>Severity</span><span>Source</span><span>Message</span></div>{visibleLogs.length ? visibleLogs.map((item, index) => <div key={`${item.source}-${index}`}><time>{item.at ? formatMetricTime(item.at, true) : "—"}</time><span className={`severity ${item.severity.toLowerCase()}`}>{item.severity}</span><code title={item.source}>{item.source}</code><pre title={item.line}>{item.line}</pre></div>) : <p>No worker-agent log lines are available yet.</p>}{combined.length > 7 && <footer><span>Showing {visibleLogs.length} of {combined.length} bounded log lines</span><button className="link-button" onClick={() => setShowAllLogs(current => !current)}>{showAllLogs ? "Show latest 7" : "View all logs"}</button></footer>}</div>
    </section>
    <div className="debug-bottom-grid"><section className="worker-card active-containers"><h2>Running containers</h2>{worker.activeAttempts?.length ? worker.activeAttempts.map(attempt => <article key={attempt.attemptId}><Box size={18} /><div><b>{attempt.image}</b><code>{attempt.executionId ?? "Container starting"}</code></div><span>Attempt #{attempt.attemptNumber}</span></article>) : <p>No active worker containers.</p>}</section>
      <section className="worker-card developer-tools"><h2>Developer tools</h2><button onClick={() => navigator.clipboard.writeText(payload)}><Copy size={16} /> Copy diagnostics</button><p>Read-only diagnostics are available. Interactive shell access is intentionally disabled.</p></section></div>
    <section className="worker-card heartbeat-payload"><header><h2>Recent heartbeat payload</h2><button onClick={() => navigator.clipboard.writeText(payload)}><Copy size={15} /> Copy</button></header><pre>{payload}</pre></section>
  </div>;
}

function friendly(value: string) { return value.toLowerCase().replaceAll("_", " ").replace(/(^|\s)\S/g, match => match.toUpperCase()); }
function severity(line: string) { const value = line.toLowerCase(); return value.includes("error") || value.includes("exception") ? "Error" : value.includes("warn") ? "Warn" : "Info"; }
function formatMetricTime(value: string, includeSeconds = false) {
  return new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit", second: includeSeconds ? "2-digit" : undefined, hour12: false }).format(new Date(value));
}
function parseAgentLog(line: string, fallbackSource: string) {
  const match = line.match(/^(\S+)\s+(TRACE|DEBUG|INFO|WARN|ERROR)\s+\d+\s+---(?:\s+\[[^\]]*\])+\s+(\S+)\s+:\s+(.*)$/);
  return {
    at: match?.[1] ?? null,
    severity: match?.[2] ? friendly(match[2]) : severity(line),
    source: match?.[3] ?? fallbackSource,
    line: match?.[4] ?? line,
  };
}
