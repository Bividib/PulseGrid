import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { jobsApi } from "../api/jobs";
import { qk } from "../lib/queryKeys";
import { Empty, ErrorState, Loading } from "./States";
const tabs = [
  "overview",
  "configuration",
  "resources",
  "attempts",
  "metrics",
  "logs",
  "events",
];
export function JobDetailPage() {
  const { jobId: id = "" } = useParams<{ jobId: string }>();
  const [p, setP] = useSearchParams();
  const tab = p.get("tab") ?? "overview";
  const qc = useQueryClient();
  const job = useQuery({
    queryKey: qk.job(id),
    queryFn: () => jobsApi.detail(id),
    retry: false,
  });
  const attempts = useQuery({
    queryKey: qk.attempts(id),
    queryFn: () => jobsApi.attempts(id),
    enabled: ["attempts", "metrics", "logs"].includes(tab),
  });
  const events = useQuery({
    queryKey: qk.events(id),
    queryFn: () => jobsApi.events(id),
    enabled: tab === "events",
  });
  const selected = attempts.data?.at(-1);
  const logs = useQuery({
    queryKey: ["logs", id, selected?.attemptId, "stdout"],
    queryFn: () => jobsApi.logs(id, selected!.attemptId, "stdout"),
    enabled: tab === "logs" && !!selected,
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
  const j = job.data!;
  return (
    <main className="page">
      <header className="page-title">
        <div>
          <Link to="/jobs">← Jobs</Link>
          <h1>{j.name}</h1>
          <span className={`status ${j.status.toLowerCase()}`}>{j.status}</span>
        </div>
        <Link className="button" to={`/create?clone=${j.id}`}>Clone</Link>
        {[
          "QUEUED",
          "ROUTED",
          "SCHEDULED",
          "STARTING",
          "RUNNING",
          "RETRYING",
        ].includes(j.status) && (
          <button
            onClick={() => {
              if (confirm("Cancel this job?")) cancel.mutate();
            }}
          >
            Cancel
          </button>
        )}
      </header>
      <nav className="tabs" aria-label="Job detail tabs">
        {tabs.map((t) => (
          <button
            key={t}
            aria-current={tab === t ? "page" : undefined}
            onClick={() => setP({ tab: t })}
          >
            {t[0].toUpperCase() + t.slice(1)}
          </button>
        ))}
      </nav>
      {tab === "overview" && (
        <section className="panel">
          <h2>Lifecycle</h2>
          <dl>
            <dt>Job ID</dt>
            <dd>
              <code>{j.id}</code>
            </dd>
            <dt>Placement</dt>
            <dd>
              {j.clusterName ??
                j.actualRegion ??
                j.preferredRegion ??
                "Not placed"}
              {j.workerName && ` · ${j.workerName}`}
            </dd>
            <dt>Created</dt>
            <dd>{new Date(j.createdAt).toLocaleString()}</dd>
            <dt>Retries</dt>
            <dd>
              {j.retryCount} / {j.maxRetries}
            </dd>
            <dt>Last error</dt>
            <dd>{j.lastError ?? "—"}</dd>
          </dl>
        </section>
      )}
      {tab === "configuration" && (
        <section className="panel">
          <h2>Configuration</h2>
          <dl>
            <dt>Image</dt>
            <dd>
              <code>{j.image}</code>
            </dd>
            <dt>Command</dt>
            <dd>
              <code>{j.command}</code>
            </dd>
            <dt>Environment</dt>
            <dd>
              {Object.entries(j.redactedEnvironment).map(([k, v]) => (
                <div key={k}>
                  <code>
                    {k}={v}
                  </code>
                </div>
              ))}
              {j.sensitiveEnvironmentKeys.map((k) => (
                <div key={k}>
                  <code>{k}=••••</code>
                </div>
              ))}
            </dd>
            <dt>Region policy</dt>
            <dd>
              {j.regionMode} {j.preferredRegion}
            </dd>
            <dt>Schedule / deadline</dt>
            <dd>
              {j.scheduledFor ?? "Immediate"} / {j.deadlineAt ?? "None"}
            </dd>
          </dl>
        </section>
      )}
      {tab === "resources" && (
        <section className="panel">
          <h2>Requested resources</h2>
          <p>
            {j.requestedCpu} CPU · {j.requestedMemoryMb} MB memory ·{" "}
            {j.requestedVramMb ?? 0} MB VRAM
          </p>
        </section>
      )}
      {["attempts", "metrics"].includes(tab) && (
        <section className="panel">
          <h2>{tab === "metrics" ? "Persisted measurements" : "Attempts"}</h2>
          {attempts.isLoading ? (
            <Loading />
          ) : !attempts.data?.length ? (
            <Empty text="No attempts yet." />
          ) : (
            <table>
              <thead>
                <tr>
                  <th>#</th>
                  <th>Status</th>
                  <th>Placement</th>
                  <th>Duration / exit</th>
                </tr>
              </thead>
              <tbody>
                {attempts.data.map((a) => (
                  <tr key={a.attemptId}>
                    <td>{a.attemptNumber}</td>
                    <td>{a.status}</td>
                    <td>
                      {a.region ?? "—"} {a.workerName}
                    </td>
                    <td>
                      {a.exitCode ?? "—"} {a.failureSummary}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>
      )}
      {tab === "logs" && (
        <section className="panel">
          <h2>Bounded stdout tail</h2>
          {!selected ? (
            <Empty text="No attempt is available." />
          ) : logs.isLoading ? (
            <Loading />
          ) : logs.data?.available ? (
            <pre>{logs.data.lines.join("\n")}</pre>
          ) : (
            <Empty text="No stdout log is available." />
          )}
        </section>
      )}
      {tab === "events" && (
        <section className="panel">
          <h2>Safe lifecycle events</h2>
          {events.data?.map((e) => (
            <article key={e.eventId}>
              <b>{e.eventType}</b>
              <time>{new Date(e.createdAt).toLocaleString()}</time>
            </article>
          )) ?? <Loading />}
        </section>
      )}
    </main>
  );
}
