import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { jobsApi } from "../api/jobs";
import { qk } from "../lib/queryKeys";
import { Empty, ErrorState, Loading } from "./States";
const terminal = [
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
  "TIMED_OUT",
  "DEAD_LETTER",
];
export function JobsPage({ history = false }: { history?: boolean }) {
  const [p, setP] = useSearchParams();
  const requestParams = new URLSearchParams(p);
  if (history && !requestParams.has("status"))
    terminal.forEach((s) => requestParams.append("status", s));
  const search = "?" + requestParams.toString();
  const q = useQuery({
    queryKey: qk.jobs(search),
    queryFn: () => jobsApi.list(search),
  });
  if (q.isLoading) return <Loading />;
  if (q.isError) return <ErrorState retry={() => q.refetch()} />;
  const data = q.data!;
  return (
    <main className="page">
      <header className="page-title">
        <div>
          <h1>{history ? "History" : "Jobs"}</h1>
          <p>{data.totalItems} jobs</p>
        </div>
        <Link className="button" to="/create">
          New Job
        </Link>
      </header>
      <form className="filters" onSubmit={(e) => e.preventDefault()}>
        <label>
          Search
          <input
            value={p.get("q") ?? ""}
            onChange={(e) => {
              const n = new URLSearchParams(p);
              e.target.value ? n.set("q", e.target.value) : n.delete("q");
              n.set("page", "0");
              setP(n);
            }}
          />
        </label>
        <label>
          Status
          <select
            value={p.getAll("status")[0] ?? ""}
            onChange={(e) => {
              const n = new URLSearchParams(p);
              n.delete("status");
              if (e.target.value) n.append("status", e.target.value);
              n.set("page", "0");
              setP(n);
            }}
          >
            <option value="">All</option>
            {[...terminal, "QUEUED", "RUNNING", "RETRYING"].map((s) => (
              <option key={s}>{s}</option>
            ))}
          </select>
        </label>
        <button
          type="button"
          onClick={() => {
            const next = new URLSearchParams();
            if (history) terminal.forEach((x) => next.append("status", x));
            setP(next);
          }}
        >
          Clear
        </button>
      </form>
      {!data.items.length ? (
        <Empty text="No jobs match these filters." />
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Status</th>
                <th>Placement</th>
                <th>Priority</th>
                <th>Created</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((j) => (
                <tr key={j.id}>
                  <td>
                    <Link to={`/jobs/${j.id}`}>{j.name}</Link>
                  </td>
                  <td>
                    <span className={`status ${j.status.toLowerCase()}`}>
                      {j.status}
                    </span>
                  </td>
                  <td>
                    {j.actualRegion ?? j.preferredRegion ?? "any"}
                    {j.workerName ? ` · ${j.workerName}` : ""}
                  </td>
                  <td>{j.priority}</td>
                  <td>{new Date(j.createdAt).toLocaleString()}</td>
                  <td>
                    <Link to={`/jobs/${j.id}`}>View</Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <nav className="pagination" aria-label="Pagination">
        <button
          disabled={data.page === 0}
          onClick={() => {
            const n = new URLSearchParams(p);
            n.set("page", String(data.page - 1));
            setP(n);
          }}
        >
          Previous
        </button>
        <span>
          Page {data.page + 1} of {Math.max(data.totalPages, 1)}
        </span>
        <button
          disabled={data.page + 1 >= data.totalPages}
          onClick={() => {
            const n = new URLSearchParams(p);
            n.set("page", String(data.page + 1));
            setP(n);
          }}
        >
          Next
        </button>
      </nav>
    </main>
  );
}
export const HistoryPage = () => <JobsPage history />;
