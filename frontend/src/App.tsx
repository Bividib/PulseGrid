import { Activity, Boxes, Play, Server, Workflow } from "lucide-react";
import { FormEvent, useEffect, useMemo, useState } from "react";
import { QueryClient, QueryClientProvider, useQuery } from "@tanstack/react-query";
import "./App.css";

const queryClient = new QueryClient();

type JobRow = {
  id: string;
  name: string;
  image: string;
  command: string;
  status: string;
  queued_at?: string;
};

function fetchJobs(): Promise<JobRow[]> {
  return fetch("/api/jobs").then((response) => response.ok ? response.json() : []);
}

function Dashboard() {
  const { data: jobs = [], refetch } = useQuery({ queryKey: ["jobs"], queryFn: fetchJobs });
  const [wsStatus, setWsStatus] = useState("disconnected");

  useEffect(() => {
    const socket = new WebSocket(`${window.location.protocol === "https:" ? "wss" : "ws"}://${window.location.host}/ws`);
    socket.onopen = () => setWsStatus("connected");
    socket.onclose = () => setWsStatus("disconnected");
    socket.onmessage = () => void refetch();
    return () => socket.close();
  }, [refetch]);

  const queuedCount = useMemo(() => jobs.filter((job) => job.status === "QUEUED").length, [jobs]);

  async function submitJob(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const formData = new FormData(event.currentTarget);
    await fetch("/api/jobs", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        name: formData.get("name"),
        image: formData.get("image"),
        command: formData.get("command"),
        regionMode: formData.get("regionMode"),
        preferredRegion: formData.get("preferredRegion") || null,
        requestedCpu: Number(formData.get("requestedCpu")),
        requestedMemoryMb: Number(formData.get("requestedMemoryMb")),
        priority: Number(formData.get("priority")),
        timeoutSeconds: Number(formData.get("timeoutSeconds")),
        maxRetries: Number(formData.get("maxRetries")),
        environment: {},
        tags: {}
      })
    });
    event.currentTarget.reset();
    await refetch();
  }

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">PulseGrid</div>
        <div className="nav-item"><Workflow size={18} /> Jobs</div>
        <div className="nav-item"><Server size={18} /> Clusters</div>
        <div className="nav-item"><Boxes size={18} /> Workers</div>
        <div className="nav-item"><Activity size={18} /> Metrics</div>
      </aside>
      <main className="main">
        <div className="topbar">
          <h1 className="page-title">Research Jobs</h1>
          <span className="status-pill">WebSocket {wsStatus} · {queuedCount} queued</span>
        </div>

        <div className="dashboard-grid">
          <section className="panel">
            <h2>Submit Job</h2>
            <form className="job-form" onSubmit={submitJob}>
              <label className="wide">Name<input name="name" defaultValue="Example sleep job" required /></label>
              <label>Image<input name="image" defaultValue="python:3.11" required /></label>
              <label>Command<input name="command" defaultValue={'python -c \'print("hello pulsegrid")\''} required /></label>
              <label>Region Mode
                <select name="regionMode" defaultValue="ANY">
                  <option value="ANY">ANY</option>
                  <option value="PREFER">PREFER</option>
                  <option value="REQUIRE">REQUIRE</option>
                </select>
              </label>
              <label>Preferred Region<input name="preferredRegion" placeholder="eu" /></label>
              <label>CPU<input name="requestedCpu" type="number" min="1" defaultValue="1" /></label>
              <label>Memory MB<input name="requestedMemoryMb" type="number" min="1" defaultValue="512" /></label>
              <label>Priority<input name="priority" type="number" defaultValue="0" /></label>
              <label>Timeout Seconds<input name="timeoutSeconds" type="number" min="1" defaultValue="60" /></label>
              <label>Max Retries<input name="maxRetries" type="number" min="0" defaultValue="1" /></label>
              <button className="primary-button wide" type="submit"><Play size={16} /> Submit</button>
            </form>
          </section>

          <section className="panel">
            <h2>Job Queue</h2>
            <table className="table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Status</th>
                  <th>Image</th>
                </tr>
              </thead>
              <tbody>
                {jobs.map((job) => (
                  <tr key={job.id}>
                    <td>{job.name}</td>
                    <td>{job.status}</td>
                    <td>{job.image}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        </div>
      </main>
    </div>
  );
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <Dashboard />
    </QueryClientProvider>
  );
}
