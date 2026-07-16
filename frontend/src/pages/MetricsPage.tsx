import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { metricsApi } from "../api/metrics";
import { topologyApi } from "../api/topology";
import { Empty, ErrorState, Loading } from "./States";
import { formatDateTime } from "../lib/format";

export function MetricsPage() {
  const clusters = useQuery({
    queryKey: ["clusters"],
    queryFn: topologyApi.clusters,
  });
  const workers = useQuery({
    queryKey: ["workers"],
    queryFn: topologyApi.workers,
  });
  const [type, setType] = useState("cluster");
  const [id, setId] = useState("");
  const [metric, setMetric] = useState("cpu_used");
  const targets =
    type === "cluster"
      ? (clusters.data ?? []).map((cluster) => ({
          id: cluster.clusterId,
          label: cluster.name,
        }))
      : (workers.data ?? []).map((worker) => ({
          id: worker.workerId,
          label: worker.workerName,
        }));
  const selected = id || targets[0]?.id || "";
  const series = useQuery({
    queryKey: ["metrics", type, selected, metric],
    queryFn: () => metricsApi.range(type, selected, metric),
    enabled: !!selected,
    refetchInterval: 15_000,
  });
  const points = series.data?.points ?? [];
  const max = Math.max(1, ...points.map((point) => point.value));
  const path = points
    .map(
      (point, index) =>
        `${index ? "L" : "M"} ${points.length === 1 ? 0 : (index / (points.length - 1)) * 700} ${220 - (point.value / max) * 200}`,
    )
    .join(" ");
  return (
    <main className="page">
      <header className="page-title">
        <div>
          <h1>Metrics</h1>
          <p>Real retained samples · last hour · gaps are not interpolated</p>
        </div>
      </header>
      <section className="filters">
        <label>
          Scope
          <select
            value={type}
            onChange={(event) => {
              setType(event.target.value);
              setId("");
            }}
          >
            <option value="cluster">Cluster</option>
            <option value="worker">Worker</option>
          </select>
        </label>
        <label>
          Target
          <select
            value={selected}
            onChange={(event) => setId(event.target.value)}
          >
            {targets.map((target) => (
              <option key={target.id} value={target.id}>
                {target.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Metric
          <select
            value={metric}
            onChange={(event) => setMetric(event.target.value)}
          >
            <option value="cpu_used">CPU used</option>
            <option value="memory_used_mb">Memory used MB</option>
            {type === "cluster" && (
              <>
                <option value="queue_depth">Queue depth</option>
                <option value="running_attempts">Running attempts</option>
              </>
            )}
          </select>
        </label>
      </section>
      {series.isLoading ? (
        <Loading />
      ) : series.isError ? (
        <ErrorState retry={() => series.refetch()} />
      ) : !points.length ? (
        <Empty text="No samples exist in this range. Missing periods are not treated as zero." />
      ) : (
        <section className="panel metric-chart">
          <h2>{metric.replaceAll("_", " ")}</h2>
          <svg
            viewBox="0 0 700 240"
            role="img"
            aria-label={`${metric} time series with ${points.length} sampled buckets`}
          >
            <path d={path} fill="none" stroke="currentColor" strokeWidth="3" />
          </svg>
          <p>
            Latest <b>{points.at(-1)?.value.toFixed(2)}</b> · Peak{" "}
            <b>{max.toFixed(2)}</b> · {points.length} buckets
          </p>
          <div
            className="table-wrap"
            tabIndex={0}
            role="region"
            aria-label="Metric samples table"
          >
            <table>
              <thead>
                <tr>
                  <th>Time (UTC)</th>
                  <th>Value</th>
                  <th>Samples</th>
                </tr>
              </thead>
              <tbody>
                {points.slice(-20).map((point) => (
                  <tr key={point.at}>
                    <td>{formatDateTime(point.at)}</td>
                    <td>{point.value.toFixed(2)}</td>
                    <td>{point.samples}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </main>
  );
}
