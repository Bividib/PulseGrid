import { useMemo, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  CalendarDays,
  Clock3,
  Gauge,
  PlayCircle,
  RefreshCw,
  RotateCcw,
  Timer,
  TrendingDown,
  TrendingUp,
} from "lucide-react";
import type { LucideIcon } from "lucide-react";
import type { Cluster } from "../../api/contracts";
import { topologyApi } from "../../api/topology";
import { ErrorState, Loading } from "../../pages/States";

const metrics: Array<{
  key: string;
  label: string;
  description: string;
  icon: LucideIcon;
  format: (value: number) => string;
}> = [
  { key: "average_wait_time", label: "Average Wait Time", description: "Across queued jobs", icon: Clock3, format: duration },
  { key: "throughput", label: "Throughput", description: "Average over selected period", icon: TrendingUp, format: (value) => `${value.toFixed(1)} jobs/min` },
  { key: "average_execution_time", label: "Average Execution Time", description: "Across completed jobs", icon: Timer, format: duration },
  { key: "time_to_start", label: "Average Time to Start", description: "Queue to running", icon: PlayCircle, format: duration },
  { key: "retry_rate", label: "Retry Rate", description: "Attempts retried over selected period", icon: RefreshCw, format: (value) => `${value.toFixed(1)}%` },
];

function duration(value: number) {
  const seconds = Math.max(0, Math.round(value));
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m ${seconds % 60}s`;
  return `${Math.floor(minutes / 60)}h ${minutes % 60}m`;
}

function rangeDates(range: string, customDate: string) {
  const to = customDate ? new Date(`${customDate}T23:59:59`) : new Date();
  const milliseconds =
    range === "1h" ? 3_600_000 : range === "24h" ? 86_400_000 : range === "7d" ? 604_800_000 : 2_592_000_000;
  const from = customDate ? new Date(`${customDate}T00:00:00`) : new Date(to.getTime() - milliseconds);
  return { from, to };
}

export function ClusterMetricsTab({ cluster }: { cluster: Cluster }) {
  const [range, setRange] = useState("1h");
  const [customDate, setCustomDate] = useState("");
  const [metric, setMetric] = useState("average_wait_time");
  const dates = useMemo(() => rangeDates(range, customDate), [range, customDate]);
  const performance = useQuery({
    queryKey: ["cluster-performance", cluster.clusterId, dates.from.toISOString(), dates.to.toISOString(), metric],
    queryFn: () => topologyApi.clusterPerformance(cluster.clusterId, dates.from, dates.to, metric),
    refetchInterval: customDate ? false : 15_000,
  });
  const selected = metrics.find((item) => item.key === metric)!;
  const changePercent = performance.data?.changePercent ?? 0;
  const changeImproved = metric === "throughput" ? changePercent >= 0 : changePercent <= 0;
  const summaryValues: Record<string, number> = performance.data
    ? {
        average_wait_time: performance.data.summary.averageWaitSeconds,
        throughput: performance.data.summary.throughputJobsPerMinute,
        average_execution_time: performance.data.summary.averageExecutionSeconds,
        time_to_start: performance.data.summary.averageTimeToStartSeconds,
        retry_rate: performance.data.summary.retryRatePercent,
      }
    : {};
  const points = performance.data?.points ?? [];
  const max = Math.max(
    1,
    performance.data?.peak ?? 0,
    ...points.map((point) => point.value),
  ) * 1.15;
  const coordinates = points.map((point, index) => ({
    x: points.length === 1 ? 500 : 45 + (index / (points.length - 1)) * 910,
    y: 220 - (point.value / max) * 170,
  }));
  const line = coordinates.map((point, index) => `${index ? "L" : "M"}${point.x},${point.y}`).join(" ");
  const area = coordinates.length ? `${line} L${coordinates.at(-1)!.x},220 L${coordinates[0].x},220 Z` : "";
  const rangeLabels: Record<string, string> = { "1h": "1h", "24h": "24h", "7d": "7d", "30d": "30d" };
  const chartFrom = performance.data ? new Date(performance.data.from) : dates.from;
  const chartTo = performance.data ? new Date(performance.data.to) : dates.to;
  const timeLabels = Array.from({ length: 7 }, (_, index) => {
    const at = new Date(
      chartFrom.getTime() +
        ((chartTo.getTime() - chartFrom.getTime()) * index) / 6,
    );
    return at.toLocaleString("en-GB", {
      hour: "2-digit",
      minute: "2-digit",
      day: range === "1h" ? undefined : "2-digit",
      month: range === "1h" ? undefined : "short",
    });
  });

  return (
    <section className="cluster-metrics-tab" aria-labelledby="cluster-performance-heading">
      <header className="metrics-tab-heading">
        <h2 id="cluster-performance-heading">Performance over time</h2>
        <div className="metrics-range" aria-label="Metrics time range">
          {Object.entries(rangeLabels).map(([value, label]) => (
            <button
              key={value}
              aria-pressed={!customDate && range === value}
              onClick={() => { setCustomDate(""); setRange(value); }}
            >
              {label}
            </button>
          ))}
          <label className={customDate ? "active" : ""}>
            <CalendarDays size={18} />
            <span className="sr-only">Custom metrics date</span>
            <input
              aria-label="Custom metrics date"
              type="date"
              value={customDate}
              max={new Date().toISOString().slice(0, 10)}
              onChange={(event) => setCustomDate(event.target.value)}
            />
          </label>
        </div>
      </header>
      {performance.isLoading ? (
        <Loading />
      ) : performance.isError ? (
        <ErrorState retry={() => performance.refetch()} />
      ) : (
        <>
          <div className="performance-cards">
            {metrics.map(({ key, label, description, icon: Icon, format }) => (
              <article key={key}>
                <i><Icon size={23} /></i>
                <span>
                  <small>{label}</small>
                  <b>{format(summaryValues[key] ?? 0)}</b>
                  <span>{description}</span>
                </span>
              </article>
            ))}
          </div>
          <article className="performance-chart-card">
            <h3>Queue performance trend</h3>
            <div className="performance-chart">
              <div className="chart-y-labels">
                {[max, max * 0.75, max * 0.5, max * 0.25, 0].map((value, index) => (
                  <span key={index}>{selected.format(value)}</span>
                ))}
              </div>
              <svg viewBox="0 0 1000 240" role="img" aria-label={`${selected.label} trend with ${points.length} points`}>
                {[50, 92.5, 135, 177.5, 220].map((y) => <line key={y} x1="45" x2="955" y1={y} y2={y} />)}
                {area && <path className="chart-area" d={area} />}
                {line && <path className="chart-line" d={line} />}
              </svg>
              {!points.length && <p>No completed lifecycle samples in this period.</p>}
              <div className="chart-x-labels">
                {timeLabels.map((label, index) => <time key={`${label}-${index}`}>{label}</time>)}
              </div>
            </div>
            <div className="chart-legend"><i />{selected.label}</div>
            <div className="metric-selector" aria-label="Chart metric">
              {metrics.map(({ key, label, icon: Icon }) => (
                <button key={key} aria-pressed={metric === key} onClick={() => setMetric(key)}>
                  <Icon size={17} />{label}
                </button>
              ))}
            </div>
            <footer className="metric-highlights">
              <div><i><TrendingUp size={22} /></i><span><small>Peak</small><b>{selected.format(performance.data?.peak ?? 0)}</b><span>Selected period</span></span></div>
              <div><i><Clock3 size={22} /></i><span><small>Latest</small><b>{selected.format(performance.data?.latest ?? 0)}</b><span>Most recent bucket</span></span></div>
              <div><i>{changePercent <= 0 ? <TrendingDown size={22} /> : <TrendingUp size={22} />}</i><span><small>Change vs previous period</small><b className={changeImproved ? "improved" : "regressed"}>{changePercent.toFixed(1)}%</b><span>Comparable prior window</span></span></div>
            </footer>
          </article>
        </>
      )}
    </section>
  );
}
