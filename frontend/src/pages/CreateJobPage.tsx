import { useEffect, useState, type FormEvent } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { useNavigate, useSearchParams } from "react-router-dom";
import { jobsApi } from "../api/jobs";
import { settingsApi } from "../api/settings";
import { topologyApi } from "../api/topology";
import { ApiError } from "../api/client";
const KEY = "pulsegrid.create-draft.v1";
type Form = {
  name: string;
  image: string;
  command: string;
  cpu: number;
  memory: number;
  vram: string;
  priority: number;
  timeout: number;
  retries: number;
  estimate: string;
  regionMode: string;
  preferredRegion: string;
  scheduledFor: string;
  deadlineAt: string;
  environment: string;
  tags: string;
};
const initial: Form = {
  name: "",
  image: "",
  command: "",
  cpu: 1,
  memory: 512,
  vram: "",
  priority: 0,
  timeout: 60,
  retries: 1,
  estimate: "",
  regionMode: "ANY",
  preferredRegion: "",
  scheduledFor: "",
  deadlineAt: "",
  environment: "",
  tags: "",
};
function pairs(text: string) {
  const out: Record<string, string> = {};
  for (const line of text.split("\n").filter(Boolean)) {
    const i = line.indexOf("=");
    if (i < 1) throw new Error(`Use KEY=value: ${line}`);
    const k = line.slice(0, i).trim();
    if (k in out) throw new Error(`Duplicate key: ${k}`);
    out[k] = line.slice(i + 1).trim();
  }
  return out;
}
export function CreateJobPage() {
  const nav = useNavigate();
  const [params] = useSearchParams();
  const cloneId = params.get("clone");
  const clone = useQuery({
    queryKey: ["clone-source", cloneId],
    queryFn: () => jobsApi.detail(cloneId!),
    enabled: !!cloneId,
  });
  const defaults = useQuery({
    queryKey: ["settings"],
    queryFn: settingsApi.get,
  });
  const clusters = useQuery({
    queryKey: ["clusters"],
    queryFn: topologyApi.clusters,
  });
  const [f, setF] = useState<Form>(() => {
    try {
      return JSON.parse(sessionStorage.getItem(KEY) ?? "null") ?? initial;
    } catch {
      return initial;
    }
  });
  const [error, setError] = useState("");
  useEffect(() => {
    if (clone.data && !sessionStorage.getItem(KEY)) {
      const source = clone.data;
      setF({
        ...initial,
        name: `${source.name} clone`, image: source.image, command: source.command,
        cpu: source.requestedCpu, memory: source.requestedMemoryMb, vram: source.requestedVramMb?.toString() ?? "",
        priority: source.priority, timeout: source.timeoutSeconds, retries: source.maxRetries,
        estimate: source.estimatedRuntimeSeconds?.toString() ?? "", regionMode: source.regionMode,
        preferredRegion: source.preferredRegion ?? "", environment: Object.entries(source.redactedEnvironment).map(([k, v]) => `${k}=${v}`).join("\n"),
        tags: Object.entries(source.tags).map(([k, v]) => `${k}=${v}`).join("\n"),
      });
    } else if (defaults.data && !sessionStorage.getItem(KEY) && !cloneId)
      setF((v) => ({
        ...v,
        timeout: defaults.data!.defaultTimeoutSeconds,
        retries: defaults.data!.defaultMaxRetries,
        regionMode: defaults.data!.defaultRegionMode,
        preferredRegion: defaults.data!.defaultPreferredRegion ?? "",
      }));
  }, [defaults.data, clone.data, cloneId]);
  const mutation = useMutation({
    mutationFn: jobsApi.submit,
    onSuccess: (r) => {
      sessionStorage.removeItem(KEY);
      nav(`/jobs/${r.jobId}`);
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : String(e)),
  });
  function update<K extends keyof Form>(k: K, v: Form[K]) {
    setF((x) => ({ ...x, [k]: v }));
  }
  function submit(e: FormEvent) {
    e.preventDefault();
    setError("");
    try {
      if (f.regionMode === "REQUIRE" && !f.preferredRegion)
        throw new Error("Preferred region is required.");
      mutation.mutate({
        name: f.name,
        image: f.image,
        command: f.command,
        environment: pairs(f.environment),
        tags: pairs(f.tags),
        preferredRegion:
          f.regionMode === "ANY" ? null : f.preferredRegion || null,
        regionMode: f.regionMode,
        requestedCpu: f.cpu,
        requestedMemoryMb: f.memory,
        requestedVramMb: f.vram ? Number(f.vram) : null,
        priority: f.priority,
        timeoutSeconds: f.timeout,
        maxRetries: f.retries,
        estimatedRuntimeSeconds: f.estimate ? Number(f.estimate) : null,
        scheduledFor: f.scheduledFor
          ? new Date(f.scheduledFor).toISOString()
          : null,
        deadlineAt: f.deadlineAt ? new Date(f.deadlineAt).toISOString() : null,
      });
    } catch (e) {
      setError(String((e as Error).message));
    }
  }
  return (
    <main className="page">
      <header className="page-title">
        <div>
          <h1>Create Job</h1>
          <p>Submit a trusted container workload.</p>
        </div>
      </header>
      <form className="wizard" onSubmit={submit}>
        {!!clone.data?.sensitiveEnvironmentKeys.length && <p className="warning" role="status">Sensitive environment values were omitted. Re-enter them before submission.</p>}
        {error && (
          <p role="alert" className="form-error">
            {error}
          </p>
        )}
        <fieldset>
          <legend>1. Basics</legend>
          <label>
            Name
            <input
              required
              maxLength={200}
              value={f.name}
              onChange={(e) => update("name", e.target.value)}
            />
          </label>
          <label>
            Image
            <input
              required
              value={f.image}
              onChange={(e) => update("image", e.target.value)}
              placeholder="python:3.12"
            />
          </label>
          <label>
            Command
            <textarea
              required
              value={f.command}
              onChange={(e) => update("command", e.target.value)}
            />
          </label>
          <label>
            Environment (one KEY=value per line)
            <textarea
              value={f.environment}
              onChange={(e) => update("environment", e.target.value)}
            />
          </label>
          <label>
            Tags (one KEY=value per line)
            <textarea
              value={f.tags}
              onChange={(e) => update("tags", e.target.value)}
            />
          </label>
        </fieldset>
        <fieldset>
          <legend>2. Resources</legend>
          <label>
            CPU
            <input
              type="number"
              min="1"
              value={f.cpu}
              onChange={(e) => update("cpu", +e.target.value)}
            />
          </label>
          <label>
            Memory MB
            <input
              type="number"
              min="1"
              value={f.memory}
              onChange={(e) => update("memory", +e.target.value)}
            />
          </label>
          <label>
            VRAM MB
            <input
              type="number"
              min="0"
              value={f.vram}
              onChange={(e) => update("vram", e.target.value)}
            />
          </label>
          <label>
            Estimated runtime seconds
            <input
              type="number"
              min="1"
              value={f.estimate}
              onChange={(e) => update("estimate", e.target.value)}
            />
          </label>
        </fieldset>
        <fieldset>
          <legend>3. Execution</legend>
          <label>
            Priority
            <input
              type="number"
              min="0"
              max="10"
              value={f.priority}
              onChange={(e) => update("priority", +e.target.value)}
            />
          </label>
          <label>
            Timeout seconds
            <input
              type="number"
              min="1"
              value={f.timeout}
              onChange={(e) => update("timeout", +e.target.value)}
            />
          </label>
          <label>
            Retries
            <input
              type="number"
              min="0"
              value={f.retries}
              onChange={(e) => update("retries", +e.target.value)}
            />
          </label>
          <label>
            Region mode
            <select
              value={f.regionMode}
              onChange={(e) => update("regionMode", e.target.value)}
            >
              <option>ANY</option>
              <option>PREFER</option>
              <option>REQUIRE</option>
            </select>
          </label>
          <label>
            Preferred region
            <select
              disabled={f.regionMode === "ANY"}
              value={f.preferredRegion}
              onChange={(e) => update("preferredRegion", e.target.value)}
            >
              <option value="">Select</option>
              {clusters.data?.map((c) => (
                <option key={c.region}>{c.region}</option>
              ))}
            </select>
          </label>
          <label>
            Schedule
            <input
              type="datetime-local"
              value={f.scheduledFor}
              onChange={(e) => update("scheduledFor", e.target.value)}
            />
          </label>
          <label>
            Deadline
            <input
              type="datetime-local"
              value={f.deadlineAt}
              onChange={(e) => update("deadlineAt", e.target.value)}
            />
          </label>
        </fieldset>
        <fieldset>
          <legend>4. Review and submit</legend>
          <p>
            {f.image || "No image"} · {f.cpu} CPU · {f.memory} MB ·{" "}
            {f.regionMode}
          </p>
          <div className="actions">
            <button
              type="button"
              onClick={() => {
                sessionStorage.setItem(KEY, JSON.stringify(f));
                setError("Draft saved for this browser tab.");
              }}
            >
              Save draft
            </button>
            <button
              type="button"
              onClick={() => {
                sessionStorage.removeItem(KEY);
                setF(initial);
              }}
            >
              Clear
            </button>
            <button className="button" disabled={mutation.isPending}>
              Submit job
            </button>
          </div>
        </fieldset>
      </form>
    </main>
  );
}
