import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useLocation, useParams, useSearchParams } from "react-router-dom";
import {
  AlertTriangle,
  Ban,
  CheckCircle2,
  ChevronRight,
  CircleAlert,
  Clock3,
  Play,
  RotateCcw,
  Route,
  TimerOff,
  UserRoundCheck,
  WifiOff,
  XCircle,
  type LucideIcon,
} from "lucide-react";
import { jobsApi } from "../api/jobs";
import type { Attempt, Event as JobEvent, JobDetail } from "../api/contracts";
import { StatusBadge, statusLabel } from "../components/ui/StatusBadge";
import { RegionLabel } from "../components/ui/RegionLabel";
import {
  formatDateTime,
  formatElapsed,
  friendlyFieldName,
} from "../lib/format";
import { qk } from "../lib/queryKeys";
import { Empty, ErrorState, Loading } from "./States";
import {
  ContextualBackLink,
  navigationState,
} from "../components/navigation/ContextualBackLink";

const tabs = [
  "overview",
  "configuration",
  "resources",
  "attempts",
  "logs",
  "events",
];
const cancellable = [
  "CREATED",
  "QUEUED",
  "ROUTED",
  "SCHEDULED",
  "STARTING",
  "RUNNING",
  "RETRYING",
];
const stamp = (value?: string | null) => formatDateTime(value);
function attemptLabel(attempt: Attempt) {
  return `Attempt ${attempt.attemptNumber} · ${attempt.status}`;
}

export function JobDetailPage() {
  const location = useLocation();
  const { jobId: id = "" } = useParams<{ jobId: string }>();
  const [params, setParams] = useSearchParams();
  const tab = params.get("tab") ?? "overview";
  const qc = useQueryClient();
  const job = useQuery({
    queryKey: qk.job(id),
    queryFn: () => jobsApi.detail(id),
    retry: false,
  });
  const attempts = useQuery({
    queryKey: qk.attempts(id),
    queryFn: () => jobsApi.attempts(id),
    retry: false,
    refetchInterval: (query) => {
      const current = query.state.data as Attempt[] | undefined;
      return current?.some(
        (attempt) =>
          !["SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "LOST"].includes(
            attempt.status,
          ),
      )
        ? 3_000
        : false;
    },
  });
  const events = useQuery({
    queryKey: qk.events(id),
    queryFn: () => jobsApi.events(id),
    enabled: tab === "events" || tab === "overview",
  });
  const ordered = [...(attempts.data ?? [])].sort(
    (a, b) => a.attemptNumber - b.attemptNumber,
  );
  const selected =
    ordered.find(
      (attempt) => String(attempt.attemptNumber) === params.get("attempt"),
    ) ?? ordered.at(-1);
  const stream = params.get("stream") === "stderr" ? "stderr" : "stdout";
  const previewStreams: Array<"stdout" | "stderr"> = selected
    ? [
        ...(selected.stdoutAvailable ? (["stdout"] as const) : []),
        ...(selected.stderrAvailable ? (["stderr"] as const) : []),
      ]
    : [];
  const logs = useQuery({
    queryKey: ["logs", id, selected?.attemptId, stream],
    queryFn: () => jobsApi.logs(id, selected!.attemptId, stream),
    enabled: tab === "logs" && !!selected,
    refetchInterval:
      tab === "logs" &&
      selected &&
      !["SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "LOST"].includes(
        selected.status,
      )
        ? 3_000
        : false,
  });
  const logPreview = useQuery({
    queryKey: ["log-preview", id, selected?.attemptId, previewStreams],
    queryFn: async () => {
      let emptyAvailable:
        | { available: boolean; lines: string[]; stream: "stdout" | "stderr" }
        | undefined;
      let firstError: unknown;
      for (const previewStream of previewStreams) {
        try {
          const result = await jobsApi.logs(
            id,
            selected!.attemptId,
            previewStream,
          );
          const candidate = { ...result, stream: previewStream };
          if (result.available && result.lines.length > 0) return candidate;
          if (result.available && !emptyAvailable) emptyAvailable = candidate;
        } catch (error) {
          firstError ??= error;
        }
      }
      if (emptyAvailable) return emptyAvailable;
      if (firstError) throw firstError;
      return {
        available: false,
        lines: [],
        stream: previewStreams[0] ?? ("stdout" as const),
      };
    },
    enabled: tab === "overview" && previewStreams.length > 0,
    refetchInterval:
      tab === "overview" &&
      selected &&
      !["SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "LOST"].includes(
        selected.status,
      )
        ? 3_000
        : false,
  });
  const cancel = useMutation({
    mutationFn: () => jobsApi.cancel(id),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: qk.job(id) });
      qc.invalidateQueries({ queryKey: ["jobs"] });
    },
  });
  if (job.isLoading) return <Loading />;
  if (job.isError) return <ErrorState retry={() => job.refetch()} />;
  const value = job.data!;
  function openTab(nextTab: string, extra: Record<string, string> = {}) {
    setParams({ tab: nextTab, ...extra });
  }
  return (
    <main className="page job-detail-page">
      <ContextualBackLink
        className="back-link job-back-link"
        fallbackTo="/jobs"
        fallbackLabel="Jobs"
      />
      <header className="page-title job-detail-header">
        <div>
          <div className="title-status">
            <h1>{value.name}</h1>
            <StatusBadge status={value.status} />
          </div>
          <div className="job-header-meta">
            <span>
              <b>Job ID:</b>
              <code>{value.id}</code>
            </span>
            <span>
              <b>Priority:</b>
              {value.priority}
            </span>
            <span>
              <b>Created:</b>
              {stamp(value.createdAt)}
            </span>
            <span>
              <b>Region:</b>
              <RegionLabel
                region={value.actualRegion ?? value.preferredRegion}
              />
            </span>
            <span>
              <b>Cluster:</b>
              {value.clusterName ?? "Not placed"}
            </span>
          </div>
          <p>
            <code>{value.id}</code> · Priority {value.priority} · Created{" "}
            {stamp(value.createdAt)}
          </p>
          <p>
            {value.clusterName ??
              value.actualRegion ??
              value.preferredRegion ??
              "Not placed"}
            {value.workerName && (
              <>
                {" "}
                ·{" "}
                <Link
                  to={`/workers/${value.workerId}`}
                  state={navigationState(location, "Job")}
                >
                  {value.workerName}
                </Link>
              </>
            )}
          </p>
        </div>
        <div className="header-actions">
          <button
            type="button"
            onClick={() => navigator.clipboard.writeText(value.id)}
          >
            Copy ID
          </button>
          <Link className="button secondary" to={`/create?clone=${value.id}`}>
            Clone
          </Link>
          {(selected?.stdoutAvailable || selected?.stderrAvailable) && (
            <button
              type="button"
              onClick={() =>
                openTab("logs", {
                  attempt: String(selected.attemptNumber),
                  stream:
                    logPreview.data?.stream ??
                    (selected.stdoutAvailable ? "stdout" : "stderr"),
                })
              }
            >
              Open Logs
            </button>
          )}
          {cancellable.includes(value.status) && (
            <button
              type="button"
              disabled={cancel.isPending}
              onClick={() => {
                if (confirm("Cancel this job?")) cancel.mutate();
              }}
            >
              Cancel
            </button>
          )}
        </div>
      </header>
      {cancel.isError && (
        <p className="form-error" role="alert">
          Cancellation was not accepted. Refresh the durable state and try
          again.
        </p>
      )}
      <nav className="tabs" aria-label="Job detail tabs">
        {tabs.map((item) => (
          <button
            key={item}
            aria-current={tab === item ? "page" : undefined}
            onClick={() => openTab(item)}
          >
            {item[0].toUpperCase() + item.slice(1)}
          </button>
        ))}
      </nav>
      {tab === "overview" && (
        <Overview
          value={value}
          events={events.data ?? []}
          logPreviewAvailable={previewStreams.length > 0}
          logPreviewLoading={logPreview.isLoading}
          logPreviewError={logPreview.isError}
          logLines={logPreview.data?.lines.slice(0, 50) ?? []}
          logStream={logPreview.data?.stream ?? previewStreams[0] ?? "stdout"}
          openLogs={() =>
            selected &&
            openTab("logs", {
              attempt: String(selected.attemptNumber),
              stream: logPreview.data?.stream ?? previewStreams[0] ?? "stdout",
            })
          }
          openConfiguration={() => openTab("configuration")}
        />
      )}
      {tab === "configuration" && (
        <section className="panel">
          <h2>Configuration</h2>
          <dl>
            <dt>Image</dt>
            <dd>
              <code>{value.image}</code>
            </dd>
            <dt>Shell command</dt>
            <dd>
              <code>{value.command}</code>
            </dd>
            <dt>Environment</dt>
            <dd>
              {Object.entries(value.redactedEnvironment).map(([key, item]) => (
                <div key={key}>
                  <code>
                    {key}={item}
                  </code>
                </div>
              ))}
              {value.sensitiveEnvironmentKeys.map((key) => (
                <div key={key}>
                  <code>{key}=••••</code>
                </div>
              ))}
              {!Object.keys(value.redactedEnvironment).length &&
                !value.sensitiveEnvironmentKeys.length &&
                "None"}
            </dd>
            <dt>Tags</dt>
            <dd>
              {Object.entries(value.tags).map(([key, item]) => (
                <span className="tag-chip" key={key}>
                  {key}={item}
                </span>
              ))}
            </dd>
            <dt>Region policy</dt>
            <dd>
              {value.regionMode} {value.preferredRegion}
            </dd>
            <dt>Schedule / deadline</dt>
            <dd>
              {value.scheduledFor ?? "Immediate"} / {value.deadlineAt ?? "None"}
            </dd>
          </dl>
        </section>
      )}
      {tab === "resources" && (
        <section className="panel">
          <h2>Requested resources</h2>
          <div className="metric-cards">
            <article>
              <span>CPU</span>
              <b>{value.requestedCpu}</b>
              <small>vCores</small>
            </article>
            <article>
              <span>Memory</span>
              <b>{value.requestedMemoryMb}</b>
              <small>MB</small>
            </article>
            <article>
              <span>VRAM</span>
              <b>{value.requestedVramMb ?? 0}</b>
              <small>MB</small>
            </article>
            <article>
              <span>Timeout</span>
              <b>{value.timeoutSeconds}</b>
              <small>seconds</small>
            </article>
          </div>
        </section>
      )}
      {tab === "attempts" &&
        (attempts.isLoading ? (
          <Loading />
        ) : !ordered.length ? (
          <Empty text="No attempts yet." />
        ) : (
          <AttemptTable attempts={ordered} />
        ))}
      {tab === "logs" && (
        <section className="panel">
          <div className="panel-heading">
            <h2>Bounded log tail</h2>
            <div>
              <select
                aria-label="Attempt"
                value={selected?.attemptNumber ?? ""}
                onChange={(e) =>
                  openTab("logs", { attempt: e.target.value, stream })
                }
              >
                {ordered.map((attempt) => (
                  <option key={attempt.attemptId} value={attempt.attemptNumber}>
                    {attemptLabel(attempt)}
                  </option>
                ))}
              </select>
              <select
                aria-label="Log stream"
                value={stream}
                onChange={(e) =>
                  openTab("logs", {
                    attempt: String(selected?.attemptNumber ?? ""),
                    stream: e.target.value,
                  })
                }
              >
                <option value="stdout">stdout</option>
                <option value="stderr">stderr</option>
              </select>
              <button type="button" onClick={() => logs.refetch()}>
                Refresh
              </button>
              <button
                type="button"
                disabled={!logs.data?.available}
                onClick={() =>
                  navigator.clipboard.writeText(
                    logs.data?.lines.join("\n") ?? "",
                  )
                }
              >
                Copy
              </button>
            </div>
          </div>
          {!selected ? (
            <Empty text="No attempt is available." />
          ) : logs.isLoading ? (
            <Loading />
          ) : logs.data?.available ? (
            <pre>{logs.data.lines.join("\n")}</pre>
          ) : (
            <Empty text={`No ${stream} log is available for this attempt.`} />
          )}
        </section>
      )}
      {tab === "events" &&
        (events.isLoading ? (
          <Loading />
        ) : !events.data?.length ? (
          <Empty text="No durable events recorded." />
        ) : (
          <EventHistory job={value} attempts={ordered} events={events.data} />
        ))}
      {tab === "logs" && selected && (
        <nav className="log-downloads" aria-label="Log downloads">
          {selected.stdoutAvailable && (
            <a
              className="button secondary"
              href={`/api/jobs/${id}/attempts/${selected.attemptId}/logs/stdout/download`}
            >
              Download stdout
            </a>
          )}
          {selected.stderrAvailable && (
            <a
              className="button secondary"
              href={`/api/jobs/${id}/attempts/${selected.attemptId}/logs/stderr/download`}
            >
              Download stderr
            </a>
          )}
        </nav>
      )}
    </main>
  );
}

function Overview({
  value,
  events,
  logPreviewAvailable,
  logPreviewLoading,
  logPreviewError,
  logLines,
  logStream,
  openLogs,
  openConfiguration,
}: {
  value: JobDetail;
  events: JobEvent[];
  logPreviewAvailable: boolean;
  logPreviewLoading: boolean;
  logPreviewError: boolean;
  logLines: string[];
  logStream: "stdout" | "stderr";
  openLogs: () => void;
  openConfiguration: () => void;
}) {
  const location = useLocation();
  return (
    <div className="detail-grid job-overview-grid">
      <div className="job-overview-primary">
        <section className="panel lifecycle-panel">
          <h2>Lifecycle</h2>
          <ol className="timeline">
            {[
              ["Created", value.createdAt],
              ["Queued", value.queuedAt],
              ["Routed", value.routedAt],
              ["Started", value.startedAt],
              [statusLabel(value.status), value.finishedAt],
            ].map(([label, time]) => (
              <li key={String(label)} className={time ? "complete" : "pending"}>
                <span />
                <div>
                  <b>{label}</b>
                  <time>{stamp(time)}</time>
                </div>
              </li>
            ))}
          </ol>
          {events.some((event) => event.eventType === "job.retrying") && (
            <p className="warning">
              This job entered retry backoff before its current terminal state.
            </p>
          )}
        </section>
      </div>
      <section className="panel job-summary-panel">
        <h2>Summary</h2>
        <dl className="job-summary-grid">
          <div>
            <dt>Image</dt>
            <dd>
              <code>{value.image}</code>
            </dd>
          </div>
          <div>
            <dt>Region</dt>
            <dd>
              <RegionLabel
                region={value.actualRegion ?? value.preferredRegion}
                fallback="Not placed"
              />
            </dd>
          </div>
          <div>
            <dt>Priority</dt>
            <dd>{value.priority}</dd>
          </div>
          <div>
            <dt>Start time</dt>
            <dd>{stamp(value.startedAt)}</dd>
          </div>
          <div>
            <dt>Duration</dt>
            <dd>{formatElapsed(value.startedAt, value.finishedAt)}</dd>
          </div>
          <div className={value.workerId ? "is-interactive" : undefined}>
            <dt>Worker</dt>
            <dd>
              {value.workerId && value.workerName ? (
                <Link
                  className="summary-value-link"
                  to={`/workers/${value.workerId}`}
                  state={navigationState(location, "Job")}
                >
                  {value.workerName} <ChevronRight size={14} />
                </Link>
              ) : "Not assigned"}
            </dd>
          </div>
          <div className="summary-command is-interactive">
            <dt>Command</dt>
            <dd className="summary-command-value">
              <code title={value.command}>{value.command}</code>
              <button type="button" onClick={openConfiguration} aria-label="View full command in Configuration">
                View <ChevronRight size={14} />
              </button>
            </dd>
          </div>
        </dl>
      </section>
      {logPreviewAvailable && (
        <section className="panel log-preview-panel">
          <header>
            <h2>Log preview</h2>
            <div>
              <small>
                Showing first {Math.min(50, logLines.length)} lines from{" "}
                {logStream}
              </small>
              <button type="button" onClick={openLogs}>
                View full logs <ChevronRight size={15} />
              </button>
            </div>
          </header>
          {logPreviewLoading ? (
            <p className="log-preview-empty">Loading log preview…</p>
          ) : logPreviewError ? (
            <p className="log-preview-empty">
              The preview could not be loaded. Open the Logs tab to try the full
              log.
            </p>
          ) : logLines.length > 0 ? (
            <pre>{logLines.join("\n")}</pre>
          ) : (
            <p className="log-preview-empty">
              This {logStream} log is available but contains no lines.
            </p>
          )}
        </section>
      )}
    </div>
  );
}
function AttemptTable({ attempts }: { attempts: Attempt[] }) {
  return (
    <div
      className="table-wrap"
      tabIndex={0}
      role="region"
      aria-label="Job attempts table"
    >
      <table>
        <thead>
          <tr>
            <th>Attempt</th>
            <th>Status</th>
            <th>Placement</th>
            <th>Started</th>
            <th>Finished</th>
            <th>Duration</th>
          </tr>
        </thead>
        <tbody>
          {attempts.map((attempt) => (
            <tr key={attempt.attemptId}>
              <td>
                <b>#{attempt.attemptNumber}</b>
              </td>
              <td>
                <span
                  className="attempt-status-tip"
                  title={`${statusLabel(attempt.status)}${attempt.exitCode == null ? "" : ` · Exit code ${attempt.exitCode}`}${attempt.failureSummary ? ` · ${attempt.failureSummary}` : ""}`}
                >
                  <StatusBadge status={attempt.status} />
                  {attempt.exitCode != null && (
                    <small>Exit code {attempt.exitCode}</small>
                  )}
                </span>
              </td>
              <td>
                <RegionLabel region={attempt.region} fallback="Unassigned" />
                <small className="metadata-button compact">
                  {attempt.workerName ?? "No worker"}
                </small>
              </td>
              <td>
                <time>{formatDateTime(attempt.startedAt)}</time>
              </td>
              <td>
                <time>{formatDateTime(attempt.finishedAt)}</time>
              </td>
              <td>{formatElapsed(attempt.startedAt, attempt.finishedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

type EventPresentation = {
  label: string;
  description: (event: JobEvent) => string;
  icon: LucideIcon;
  tone: "success" | "warning" | "danger" | "neutral" | "purple";
};

const EVENT_PRESENTATIONS: Record<string, EventPresentation> = {
  "job.queued": {
    label: "Job queued",
    description: () => "Job entered the scheduler queue.",
    icon: Clock3,
    tone: "success",
  },
  "job.routed": {
    label: "Job routed",
    description: (event) =>
      `Job routed to region ${String(event.payload.region ?? "selected by the scheduler")}.`,
    icon: Route,
    tone: "success",
  },
  "attempt.assigned": {
    label: "Attempt assigned",
    description: (event) =>
      `Attempt assigned to ${String(event.payload.workerName ?? "a worker")}.`,
    icon: UserRoundCheck,
    tone: "success",
  },
  "attempt.started": {
    label: "Attempt started",
    description: () => "Worker started processing the job.",
    icon: Play,
    tone: "success",
  },
  "attempt.completed": {
    label: "Attempt completed",
    description: () => "Job processing completed successfully.",
    icon: CheckCircle2,
    tone: "success",
  },
  "attempt.failed": {
    label: "Attempt failed",
    description: () => "Job processing failed.",
    icon: CircleAlert,
    tone: "danger",
  },
  "attempt.timed_out": {
    label: "Attempt timed out",
    description: () => "The execution exceeded its allowed time.",
    icon: TimerOff,
    tone: "danger",
  },
  "attempt.cancelled": {
    label: "Attempt cancelled",
    description: () => "The running attempt was cancelled.",
    icon: Ban,
    tone: "neutral",
  },
  "attempt.lost": {
    label: "Attempt lost",
    description: () => "The worker stopped reporting this attempt.",
    icon: WifiOff,
    tone: "danger",
  },
  "attempt.placement_rejected": {
    label: "Placement rejected",
    description: () => "The selected worker could not accept this attempt.",
    icon: AlertTriangle,
    tone: "warning",
  },
  "job.retrying": {
    label: "Job retrying",
    description: () => "The scheduler is waiting before the next retry.",
    icon: RotateCcw,
    tone: "warning",
  },
  "job.dead_lettered": {
    label: "Job failed",
    description: () =>
      "Maximum retries were reached, so the job entered its final failed state.",
    icon: XCircle,
    tone: "danger",
  },
  "job.dead-lettered": {
    label: "Job failed",
    description: () =>
      "Maximum retries were reached, so the job entered its final failed state.",
    icon: XCircle,
    tone: "danger",
  },
  "job.cancel_requested": {
    label: "Cancellation requested",
    description: () => "A cancellation request was sent to the active worker.",
    icon: Clock3,
    tone: "warning",
  },
  "job.cancelled": {
    label: "Job cancelled",
    description: () => "The job was cancelled.",
    icon: Ban,
    tone: "neutral",
  },
};

function eventPresentation(event: JobEvent): EventPresentation {
  return (
    EVENT_PRESENTATIONS[event.eventType] ?? {
      label: friendlyFieldName(event.eventType),
      description: () => "A durable lifecycle transition was recorded.",
      icon: Clock3,
      tone: "neutral",
    }
  );
}

function eventValue(key: string, value: unknown) {
  if (value == null) return "—";
  if (/at$/i.test(key) && typeof value === "string")
    return formatDateTime(value, value);
  if (typeof value === "boolean") return value ? "Yes" : "No";
  if (value === "DEAD_LETTER") return "Failed";
  return String(value).replaceAll("_", " ");
}

const EVENT_PRECEDENCE: Record<string, number> = {
  "job.queued": 10,
  "job.routed": 20,
  "attempt.assigned": 30,
  "attempt.started": 40,
  "job.cancel_requested": 45,
  "attempt.completed": 50,
  "attempt.failed": 50,
  "attempt.timed_out": 50,
  "attempt.cancelled": 50,
  "attempt.lost": 50,
  "attempt.placement_rejected": 50,
  "job.retrying": 60,
  "job.cancelled": 60,
  "job.dead_lettered": 70,
  "job.dead-lettered": 70,
};

function compareLifecycleEvents(left: JobEvent, right: JobEvent) {
  const chronological =
    new Date(left.createdAt).getTime() - new Date(right.createdAt).getTime();
  if (chronological) return chronological;
  return (EVENT_PRECEDENCE[left.eventType] ?? 55) -
    (EVENT_PRECEDENCE[right.eventType] ?? 55);
}

function EventRow({ event }: { event: JobEvent }) {
  const presentation = eventPresentation(event);
  const Icon = presentation.icon;
  const details = Object.entries(event.payload);
  return (
    <details className={`event-row event-${presentation.tone}`}>
      <summary>
        <span className="event-icon">
          <Icon size={18} />
        </span>
        <b>{presentation.label}</b>
        <time>{formatDateTime(event.createdAt)}</time>
        <span className="event-description">
          {presentation.description(event)}
        </span>
        <span className="event-toggle">
          <span className="show-label">View details</span>
          <span className="hide-label">Hide details</span>
          <ChevronRight size={16} />
        </span>
      </summary>
      <div className="event-details">
        {details.length ? (
          details.map(([key, value]) => (
            <div key={key}>
              <dt>{friendlyFieldName(key)}</dt>
              <dd>{eventValue(key, value)}</dd>
            </div>
          ))
        ) : (
          <p>No additional safe details were recorded.</p>
        )}
      </div>
    </details>
  );
}

function EventHistory({
  job,
  attempts,
  events,
}: {
  job: JobDetail;
  attempts: Attempt[];
  events: JobEvent[];
}) {
  const orderedEvents = [...events].sort(compareLifecycleEvents);
  const latest = orderedEvents.at(-1)!;
  const latestPresentation = eventPresentation(latest);
  const attemptIds = new Set(attempts.map((attempt) => attempt.attemptId));
  const ungrouped = orderedEvents.filter(
    (event) => !event.attemptId || !attemptIds.has(event.attemptId),
  );
  const eventTimeline = [
    ...attempts.map((attempt) => {
      const attemptEvents = orderedEvents.filter(
        (event) => event.attemptId === attempt.attemptId,
      );
      return {
        kind: "attempt" as const,
        timestamp: new Date(
          attemptEvents[0]?.createdAt ??
            attempt.startedAt ??
            attempt.finishedAt ??
            job.createdAt,
        ).getTime(),
        attempt,
        events: attemptEvents,
      };
    }),
    ...ungrouped.map((event) => ({
      kind: "event" as const,
      timestamp: new Date(event.createdAt).getTime(),
      event,
    })),
  ].sort((a, b) => {
    const chronological = a.timestamp - b.timestamp;
    if (chronological) return chronological;
    if (a.kind === b.kind) return 0;
    return a.kind === "attempt" ? -1 : 1;
  });
  const outcome =
    job.status === "DEAD_LETTER"
      ? "Failed"
      : friendlyFieldName(job.status)
          .toLowerCase()
          .replace(/^./, (value) => value.toUpperCase());
  const successfulOutcome = ["SUCCEEDED", "COMPLETED"].includes(job.status);
  const failedOutcome = [
    "FAILED",
    "DEAD_LETTER",
    "TIMED_OUT",
    "LOST",
  ].includes(job.status);
  const terminalOutcome =
    successfulOutcome || failedOutcome || job.status === "CANCELLED";
  return (
    <section className="panel event-history-panel">
      <h2>Safe lifecycle events</h2>
      <div className="event-summary">
        <div>
          <RotateCcw className="success" />
          <span>
            <small>Total attempts</small>
            <b>{attempts.length}</b>
          </span>
        </div>
        <div>
          {successfulOutcome ? (
            <CheckCircle2 className="success" />
          ) : failedOutcome ? (
            <XCircle className="danger" />
          ) : job.status === "CANCELLED" ? (
            <Ban className="warning" />
          ) : (
            <Clock3 className="success" />
          )}
          <span>
            <small>{terminalOutcome ? "Final outcome" : "Current state"}</small>
            <b>{outcome}</b>
          </span>
        </div>
        <div>
          <Clock3 className="success" />
          <span>
            <small>Latest event</small>
            <b>{latestPresentation.label}</b>
            <time>{formatDateTime(latest.createdAt)}</time>
          </span>
        </div>
      </div>
      <div className="attempt-events">
        {eventTimeline.map((entry) =>
          entry.kind === "attempt" ? (
            <section
              className="attempt-event-card"
              key={entry.attempt.attemptId}
            >
              <header>
                <h3>Attempt {entry.attempt.attemptNumber}</h3>
                <StatusBadge status={entry.attempt.status} />
                <span>Started {formatDateTime(entry.attempt.startedAt)}</span>
              </header>
              {entry.events.length ? (
                entry.events.map((event) => (
                  <EventRow event={event} key={event.eventId} />
                ))
              ) : (
                <p className="muted">
                  No durable events were recorded for this attempt.
                </p>
              )}
            </section>
          ) : (
            <section
              className="attempt-event-card standalone-event"
              key={entry.event.eventId}
            >
              <EventRow event={entry.event} />
            </section>
          ),
        )}
      </div>
    </section>
  );
}
