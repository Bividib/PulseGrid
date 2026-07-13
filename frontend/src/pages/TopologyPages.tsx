import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { topologyApi } from "../api/topology";
import { qk } from "../lib/queryKeys";
import { Empty, ErrorState, Loading } from "./States";
export function ClustersPage() {
  const q = useQuery({ queryKey: qk.clusters, queryFn: topologyApi.clusters });
  if (q.isLoading) return <Loading />;
  if (q.isError) return <ErrorState retry={() => q.refetch()} />;
  return (
    <main className="page">
      <h1>Clusters</h1>
      {!q.data?.length ? (
        <Empty text="No clusters configured." />
      ) : (
        <div className="cards">
          {q.data.map((c) => (
            <Link
              className="card"
              to={`/clusters/${c.clusterId}`}
              key={c.clusterId}
            >
              <h2>{c.name}</h2>
              <p>
                {c.region} · {c.status}
                {c.capacityStale ? " · stale capacity" : ""}
              </p>
              <p>
                {c.availableCpu ?? "—"} CPU available · {c.workerCount} workers
              </p>
            </Link>
          ))}
        </div>
      )}
    </main>
  );
}
export function ClusterDetailPage() {
  const { clusterId: id = "" } = useParams<{ clusterId: string }>();
  const q = useQuery({
    queryKey: qk.cluster(id),
    queryFn: () => topologyApi.cluster(id),
  });
  const w = useQuery({
    queryKey: ["cluster-workers", id],
    queryFn: () => topologyApi.clusterWorkers(id),
  });
  if (q.isLoading) return <Loading />;
  if (q.isError) return <ErrorState retry={() => q.refetch()} />;
  const c = q.data!;
  return (
    <main className="page">
      <Link to="/clusters">← Clusters</Link>
      <h1>{c.name}</h1>
      <section className="panel">
        <h2>Capacity</h2>
        <p>
          {c.region} · {c.status} · {c.availableCpu ?? "—"}/{c.totalCpu ?? "—"}{" "}
          CPU · {c.availableMemoryMb ?? "—"}/{c.totalMemoryMb ?? "—"} MB
        </p>
        {c.capacityStale && (
          <p className="warning">Capacity report is stale.</p>
        )}
      </section>
      <section className="panel">
        <h2>Workers</h2>
        {w.data?.map((x) => (
          <p key={x.workerId}>
            <Link to={`/workers/${x.workerId}`}>{x.workerName}</Link> ·{" "}
            {x.status} {x.busy ? "· Busy" : ""}
          </p>
        ))}
      </section>
    </main>
  );
}
export function WorkersPage() {
  const q = useQuery({ queryKey: qk.workers, queryFn: topologyApi.workers });
  if (q.isLoading) return <Loading />;
  if (q.isError) return <ErrorState retry={() => q.refetch()} />;
  return (
    <main className="page">
      <h1>Workers</h1>
      {!q.data?.length ? (
        <Empty text="No workers registered." />
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Region</th>
                <th>Health</th>
                <th>CPU</th>
                <th>State</th>
              </tr>
            </thead>
            <tbody>
              {q.data.map((w) => (
                <tr key={w.workerId}>
                  <td>
                    <Link to={`/workers/${w.workerId}`}>{w.workerName}</Link>
                  </td>
                  <td>{w.region}</td>
                  <td>
                    {w.status}
                    {w.stale ? " · stale" : ""}
                  </td>
                  <td>
                    {w.totalCpu - w.availableCpu}/{w.totalCpu}
                  </td>
                  <td>{w.busy ? "Busy" : "Available"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </main>
  );
}
export function WorkerDetailPage() {
  const { workerId: id = "" } = useParams<{ workerId: string }>();
  const q = useQuery({
    queryKey: qk.worker(id),
    queryFn: () => topologyApi.worker(id),
    retry: false,
  });
  if (q.isLoading) return <Loading />;
  if (q.isError) return <ErrorState retry={() => q.refetch()} />;
  const w = q.data!;
  return (
    <main className="page">
      <Link to="/workers">← Workers</Link>
      <h1>{w.workerName}</h1>
      <section className="panel">
        <h2>Health and resources</h2>
        <dl>
          <dt>Status</dt>
          <dd>
            {w.status}
            {w.stale ? " (stale)" : ""}
          </dd>
          <dt>Region</dt>
          <dd>{w.region}</dd>
          <dt>CPU</dt>
          <dd>
            {w.availableCpu} / {w.totalCpu} available
          </dd>
          <dt>Memory</dt>
          <dd>
            {w.availableMemoryMb} / {w.totalMemoryMb} MB available
          </dd>
          <dt>Workload</dt>
          <dd>{w.busy ? "Busy" : "Available"}</dd>
        </dl>
      </section>
    </main>
  );
}
