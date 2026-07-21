import { useEffect, useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  AlertTriangle,
  BarChart3,
  Check,
  CirclePlus,
  DoorOpen,
  Eye,
  Pencil,
  Plus,
  Trash2,
  X,
} from "lucide-react";
import type { Cluster, ClusterConfiguration } from "../../api/contracts";
import { ApiError } from "../../api/client";
import { topologyApi } from "../../api/topology";
import { formatDateTime } from "../../lib/format";
import { qk } from "../../lib/queryKeys";
import { RegionLabel } from "../../components/ui/RegionLabel";
import { Loading } from "../../pages/States";

const gb = (megabytes: number) =>
  Number((megabytes / 1024).toFixed(megabytes % 1024 ? 1 : 0));

function SectionTitle({ number, children }: { number: number; children: React.ReactNode }) {
  return (
    <h2 className="configuration-title">
      <span>{number}</span>
      {children}
    </h2>
  );
}

function ToggleSwitch({
  checked,
  disabled = false,
  label,
  onChange,
}: {
  checked: boolean;
  disabled?: boolean;
  label: string;
  onChange: (checked: boolean) => void;
}) {
  return (
    <button
      type="button"
      className="toggle-switch"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
    >
      <span aria-hidden="true" />
    </button>
  );
}

type WorkerConfirmation =
  | { kind: "routing"; workerId: string; workerName: string; enabled: boolean }
  | { kind: "remove"; workerId: string; workerName: string };

export function ClusterConfigurationTab({ cluster }: { cluster: Cluster }) {
  const queryClient = useQueryClient();
  const query = useQuery({
    queryKey: qk.clusterConfiguration(cluster.clusterId),
    queryFn: () => topologyApi.clusterConfiguration(cluster.clusterId),
  });
  const [drawer, setDrawer] = useState(false);
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [confirmation, setConfirmation] = useState<WorkerConfirmation | null>(null);
  useEffect(() => {
    if (query.data) {
      setName(query.data.cluster.name);
      setDescription(query.data.cluster.description);
    }
  }, [query.data]);
  const refresh = (value: NonNullable<typeof query.data>) => {
    queryClient.setQueryData(qk.clusterConfiguration(cluster.clusterId), value);
    queryClient.invalidateQueries({ queryKey: qk.cluster(cluster.clusterId) });
    queryClient.invalidateQueries({ queryKey: qk.clusters });
    queryClient.invalidateQueries({ queryKey: qk.workers });
  };
  const update = useMutation({
    mutationFn: () =>
      topologyApi.updateClusterConfiguration(cluster.clusterId, {
        name,
        description,
      }),
    onSuccess: (value) => {
      refresh(value);
      setEditing(false);
    },
  });
  const routing = useMutation({
    mutationFn: ({ workerId, enabled }: { workerId: string; enabled: boolean }) =>
      topologyApi.setClusterWorkerRouting(cluster.clusterId, workerId, enabled),
    onSuccess: refresh,
  });
  const remove = useMutation({
    mutationFn: (workerId: string) =>
      topologyApi.removeClusterWorker(cluster.clusterId, workerId),
    onSuccess: refresh,
  });
  if (query.isLoading) return <Loading />;
  if (!query.data) return <p className="form-error">Cluster configuration could not be loaded.</p>;
  const value = query.data;
  const capacityItems = [
    ["CPU (vCPU)", value.capacity.cpu, value.capacity.allocatedCpu, value.capacity.remainingCpu],
    ["RAM (GB)", gb(value.capacity.memoryMb), gb(value.capacity.allocatedMemoryMb), gb(value.capacity.remainingMemoryMb)],
    ["VRAM (GB)", gb(value.capacity.vramMb), gb(value.capacity.allocatedVramMb), gb(value.capacity.remainingVramMb)],
  ] as const;
  return (
    <div className="cluster-configuration">
      <div className="configuration-top-grid">
        <section className="configuration-card basic-information">
          <header>
            <SectionTitle number={1}>Basic Information</SectionTitle>
            <button className="icon-text-button" type="button" onClick={() => setEditing((current) => !current)}>
              {editing ? <X size={15} /> : <Pencil size={15} />}
              {editing ? "Cancel" : "Edit"}
            </button>
          </header>
          {editing ? (
            <form
              className="configuration-edit-form"
              onSubmit={(event) => {
                event.preventDefault();
                update.mutate();
              }}
            >
              <label>Display Name<input value={name} onChange={(event) => setName(event.target.value)} /></label>
              <label>Description / Notes<textarea value={description} onChange={(event) => setDescription(event.target.value)} /></label>
              {update.error && <p className="form-error">{update.error instanceof ApiError ? update.error.message : "Could not save the cluster."}</p>}
              <button className="primary" disabled={update.isPending}>Save changes</button>
            </form>
          ) : (
            <dl className="basic-information-grid">
              <div><dt>Display Name</dt><dd>{value.cluster.name}</dd></div>
              <div><dt>Worker Count</dt><dd>{value.workers.length}</dd></div>
              <div><dt>Region Code</dt><dd><RegionLabel region={value.cluster.region} /></dd></div>
              <div><dt>Created At</dt><dd>{formatDateTime(value.cluster.createdAt)}</dd></div>
              <div><dt>Description / Notes</dt><dd>{value.cluster.description || "No description provided."}</dd></div>
              <div><dt>Updated At</dt><dd>{formatDateTime(value.cluster.updatedAt)}</dd></div>
            </dl>
          )}
        </section>
        <section className="configuration-card capacity-limits">
          <SectionTitle number={2}>Capacity Limits</SectionTitle>
          <p>Maximum capacity for this cluster (read-only).</p>
          <div className="capacity-limit-totals">
            {capacityItems.map(([label, total]) => <div key={label}><small>{label}</small><b>{total}</b></div>)}
          </div>
          <hr />
          <p>Capacity Usage Summary</p>
          <div className="capacity-usage-grid">
            {capacityItems.map(([label, total, allocated, remaining]) => (
              <div key={label}>
                <small>{label}</small>
                <b>{allocated} / {total}</b>
                <em>{remaining} remaining</em>
                <progress value={allocated} max={total || 1} />
              </div>
            ))}
          </div>
        </section>
      </div>
      <section className="configuration-card worker-management">
        <header>
          <div>
            <SectionTitle number={3}>Worker Management</SectionTitle>
            <p>Workers belong to this cluster and region only. Routing can be disabled per worker without draining the whole cluster.</p>
          </div>
          <button type="button" onClick={() => setDrawer(true)}><Plus size={17} /> Add Worker</button>
        </header>
        <div className="configuration-table-wrap">
          <table>
            <thead><tr><th>Worker Name</th><th>Status</th><th>CPU (vCPU)</th><th>RAM (GB)</th><th>VRAM (GB)</th><th>Routing</th><th><span className="sr-only">Actions</span></th></tr></thead>
            <tbody>
              {value.workers.map((worker) => (
                <tr key={worker.workerId}>
                  <td><b>{worker.name}</b></td>
                  <td><span className={`worker-health ${worker.stale ? "stale" : ""}`}><i />{worker.stale ? "Offline" : worker.status.toLowerCase()}</span></td>
                  <td>{worker.cpu}</td><td>{gb(worker.memoryMb)}</td><td>{gb(worker.vramMb)}</td>
                  <td>
                    <ToggleSwitch
                      checked={worker.routingEnabled}
                      disabled={routing.isPending || worker.busy}
                      label={`${worker.routingEnabled ? "Disable" : "Enable"} routing for ${worker.name}`}
                      onChange={(enabled) => setConfirmation({
                        kind: "routing",
                        workerId: worker.workerId,
                        workerName: worker.name,
                        enabled,
                      })}
                    />
                  </td>
                  <td><button className="trash-button" aria-label={`Remove ${worker.name}`} disabled={remove.isPending || worker.busy} onClick={() => setConfirmation({ kind: "remove", workerId: worker.workerId, workerName: worker.name })}><Trash2 size={17} /></button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {(routing.error || remove.error) && <p className="form-error">The worker change could not be completed.</p>}
      </section>
      <section className="configuration-card configuration-activity">
        <SectionTitle number={4}>Recent Configuration Activity</SectionTitle>
        <ul>
          {value.activity.map((item) => (
            <li key={item.activityId}>
              <Check size={14} />
              <time>{formatDateTime(item.createdAt)}</time>
              {item.type.includes("ROUTING") ? <Eye size={15} /> : item.type === "WORKER_ADDED" ? <CirclePlus size={15} /> : item.type === "CLUSTER_UPDATED" ? <BarChart3 size={15} /> : <DoorOpen size={15} />}
              <span>{item.description}</span>
              <small>{item.actor}</small>
            </li>
          ))}
        </ul>
      </section>
      {drawer && <AddWorkerDrawer cluster={cluster} configuration={value} onClose={() => setDrawer(false)} onAdded={(next) => { refresh(next); setDrawer(false); }} />}
      {confirmation && (
        <WorkerConfirmationDialog
          confirmation={confirmation}
          pending={routing.isPending || remove.isPending}
          onCancel={() => setConfirmation(null)}
          onConfirm={() => {
            if (confirmation.kind === "routing") {
              routing.mutate(
                { workerId: confirmation.workerId, enabled: confirmation.enabled },
                { onSuccess: () => setConfirmation(null) },
              );
            } else {
              remove.mutate(confirmation.workerId, { onSuccess: () => setConfirmation(null) });
            }
          }}
        />
      )}
    </div>
  );
}

function WorkerConfirmationDialog({
  confirmation,
  pending,
  onCancel,
  onConfirm,
}: {
  confirmation: WorkerConfirmation;
  pending: boolean;
  onCancel: () => void;
  onConfirm: () => void;
}) {
  const removing = confirmation.kind === "remove";
  const enabling = confirmation.kind === "routing" && confirmation.enabled;
  const action = removing ? "Remove worker" : enabling ? "Enable routing" : "Disable routing";
  return (
    <div className="worker-confirm-layer" onMouseDown={(event) => event.target === event.currentTarget && onCancel()}>
      <section
        className="worker-confirm-dialog"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="worker-confirm-title"
        aria-describedby="worker-confirm-description"
      >
        <div className={`worker-confirm-icon ${removing ? "danger" : ""}`}>
          {removing ? <Trash2 size={20} /> : <AlertTriangle size={20} />}
        </div>
        <div>
          <h2 id="worker-confirm-title">Are you sure?</h2>
          <p id="worker-confirm-description">
            {removing
              ? `Remove ${confirmation.workerName} from this cluster? Its job history will be retained.`
              : `${action} for ${confirmation.workerName}? ${
                  enabling
                    ? "The worker will be eligible to receive new work."
                    : "The worker will stop receiving new work."
                }`}
          </p>
        </div>
        <footer>
          <button type="button" onClick={onCancel} disabled={pending}>Cancel</button>
          <button type="button" className={removing ? "danger" : "primary"} onClick={onConfirm} disabled={pending}>
            {pending ? "Please wait…" : action}
          </button>
        </footer>
      </section>
    </div>
  );
}

function AddWorkerDrawer({
  cluster,
  configuration,
  onClose,
  onAdded,
}: {
  cluster: Cluster;
  configuration: ClusterConfiguration;
  onClose: () => void;
  onAdded: (value: ClusterConfiguration) => void;
}) {
  const [name, setName] = useState("");
  const [cpu, setCpu] = useState("");
  const [memoryGb, setMemoryGb] = useState("");
  const [vramGb, setVramGb] = useState("");
  const [notes, setNotes] = useState("");
  const [start, setStart] = useState(true);
  const numbers = useMemo(() => ({
    cpu: Number(cpu),
    memoryMb: Math.round(Number(memoryGb) * 1024),
    vramMb: Math.round(Number(vramGb || 0) * 1024),
  }), [cpu, memoryGb, vramGb]);
  const fits = numbers.cpu > 0 && numbers.memoryMb > 0 && numbers.vramMb >= 0
    && numbers.cpu <= configuration.capacity.remainingCpu
    && numbers.memoryMb <= configuration.capacity.remainingMemoryMb
    && numbers.vramMb <= configuration.capacity.remainingVramMb;
  const mutation = useMutation({
    mutationFn: () => topologyApi.addClusterWorker(cluster.clusterId, {
      name, ...numbers, notes, startOnSubmit: start,
    }),
    onSuccess: onAdded,
  });
  return (
    <div className="worker-drawer-layer" role="presentation" onMouseDown={(event) => event.target === event.currentTarget && onClose()}>
      <aside className="worker-drawer" role="dialog" aria-modal="true" aria-labelledby="add-worker-title">
        <header><h2 id="add-worker-title">Add Worker</h2><button aria-label="Close add worker" onClick={onClose}><X /></button></header>
        <div className="drawer-cluster-summary">
          <span>Cluster</span><b>{configuration.cluster.name}</b>
          <span>Region</span><b><RegionLabel region={configuration.cluster.region} /></b>
          <span>Workers</span><b>{configuration.workers.length}</b>
        </div>
        <form onSubmit={(event) => { event.preventDefault(); if (fits) mutation.mutate(); }}>
          <label>Worker Name<input required placeholder="e.g., worker-gpu-a" value={name} onChange={(event) => setName(event.target.value)} /></label>
          <label>CPU (vCPU)<input required min="1" type="number" placeholder="e.g., 4" value={cpu} onChange={(event) => setCpu(event.target.value)} /></label>
          <label>RAM (GB)<input required min="0.1" step="0.1" type="number" placeholder="e.g., 16" value={memoryGb} onChange={(event) => setMemoryGb(event.target.value)} /></label>
          <label>VRAM (GB)<input min="0" step="0.1" type="number" placeholder="e.g., 32" value={vramGb} onChange={(event) => setVramGb(event.target.value)} /></label>
          <label>Notes (optional)<textarea placeholder="Add any notes about this worker…" value={notes} onChange={(event) => setNotes(event.target.value)} /></label>
          <div className="start-worker-toggle">
            <span><b>Start on submit</b><small>Automatically start the worker after it is created.</small></span>
            <ToggleSwitch checked={start} label="Start worker on submit" onChange={setStart} />
          </div>
          <div className="capacity-validation">
            <h3>Capacity Validation</h3>
            <div className="capacity-validation-head"><span /><small>Remaining</small><small>After Addition</small></div>
            {[
              ["CPU (vCPU)", configuration.capacity.remainingCpu, numbers.cpu, configuration.capacity.cpu],
              ["RAM (GB)", gb(configuration.capacity.remainingMemoryMb), Number(memoryGb || 0), gb(configuration.capacity.memoryMb)],
              ["VRAM (GB)", gb(configuration.capacity.remainingVramMb), Number(vramGb || 0), gb(configuration.capacity.vramMb)],
            ].map(([label, remaining, requested, total]) => <div key={String(label)}><span>{label}</span><b>{remaining}</b><b>{Math.max(0, Number(remaining) - Number(requested))} / {total}</b></div>)}
            <p className={fits ? "valid" : "invalid"}>{fits ? <Check size={15} /> : <X size={15} />}{fits ? "This worker can be provisioned." : "Enter resources within the remaining cluster capacity."}</p>
          </div>
          {mutation.error && <p className="form-error">{mutation.error instanceof ApiError ? mutation.error.message : "The worker could not be added."}</p>}
          <footer><button type="button" onClick={onClose}>Cancel</button><button className="primary" disabled={!fits || !name.trim() || mutation.isPending}>Add Worker</button></footer>
        </form>
      </aside>
    </div>
  );
}
