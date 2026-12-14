import {
  useEffect,
  useMemo,
  useState,
  type FormEvent,
  type MouseEvent,
} from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { useNavigate, useSearchParams } from "react-router-dom";
import {
  ArrowLeft,
  ArrowRight,
  CheckCircle2,
  ChevronDown,
  LoaderCircle,
  Save,
  Settings as SettingsIcon,
} from "lucide-react";
import { jobsApi } from "../api/jobs";
import { settingsApi } from "../api/settings";
import { topologyApi } from "../api/topology";
import { ApiError } from "../api/client";
import { EnvironmentEditor } from "../features/jobs/KeyValueEditor";
import { TagEditor } from "../features/jobs/TagEditor";
import {
  isLikelySecret,
  keyValueRow,
  rowsToRecord,
  type KeyValueRow,
} from "../features/jobs/envFile";

const DRAFT_KEY = "pulsegrid.create-draft.v2";
const STEPS = [
  ["Basics", "Job details and inputs"],
  ["Resources", "Compute and runtime resources"],
  ["Execution", "Scheduling and behavior"],
  ["Review", "Confirm and submit"],
] as const;
type Form = {
  name: string;
  image: string;
  command: string;
  cpu: number;
  memory: number;
  vram: string;
  estimate: string;
  priority: number;
  timeout: number;
  retries: number;
  regionMode: string;
  preferredRegion: string;
  scheduledFor: string;
  deadlineAt: string;
  environment: KeyValueRow[];
  tags: KeyValueRow[];
};
type Draft = { version: 2; form: Form };
function initialForm(): Form {
  return {
    name: "",
    image: "",
    command: "",
    cpu: 1,
    memory: 512,
    vram: "",
    estimate: "",
    priority: 0,
    timeout: 60,
    retries: 1,
    regionMode: "ANY",
    preferredRegion: "",
    scheduledFor: "",
    deadlineAt: "",
    environment: [],
    tags: [],
  };
}
function readDraft(): Draft | null {
  try {
    const parsed = JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? "null");
    return parsed?.version === 2 ? parsed : null;
  } catch {
    return null;
  }
}
function rows(record: Record<string, string>) {
  return Object.entries(record).map(([key, value]) => keyValueRow(key, value));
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
  const tagSuggestions = useQuery({
    queryKey: ["job-tag-suggestions"],
    queryFn: () => jobsApi.tagSuggestions("", 30),
  });
  const savedDraft = useMemo(readDraft, []);
  const [draftPrompt, setDraftPrompt] = useState(!!savedDraft && !cloneId);
  const [f, setF] = useState<Form>(initialForm);
  const [step, setStep] = useState(0);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  useEffect(() => {
    if (clone.data && !draftPrompt) {
      const source = clone.data;
      setF({
        ...initialForm(),
        name: `${source.name} clone`,
        image: source.image,
        command: source.command,
        cpu: source.requestedCpu,
        memory: source.requestedMemoryMb,
        vram: source.requestedVramMb?.toString() ?? "",
        estimate: source.estimatedRuntimeSeconds?.toString() ?? "",
        priority: source.priority,
        timeout: source.timeoutSeconds,
        retries: source.maxRetries,
        regionMode: source.regionMode,
        preferredRegion: source.preferredRegion ?? "",
        environment: rows(source.redactedEnvironment),
        tags: rows(source.tags),
      });
    } else if (defaults.data && !cloneId && !savedDraft)
      setF((value) => ({
        ...value,
        timeout: defaults.data!.defaultTimeoutSeconds,
        retries: defaults.data!.defaultMaxRetries,
        regionMode: defaults.data!.defaultRegionMode,
        preferredRegion: defaults.data!.defaultPreferredRegion ?? "",
      }));
  }, [clone.data, defaults.data, cloneId, draftPrompt, savedDraft]);
  const mutation = useMutation({
    mutationFn: jobsApi.submit,
    onSuccess: (result) => {
      sessionStorage.removeItem(DRAFT_KEY);
      nav(`/jobs/${result.jobId}`);
    },
    onError: (reason) => {
      if (reason instanceof ApiError) {
        setError(reason.message);
        setFieldErrors(reason.body.fieldErrors ?? {});
      } else setError(String(reason));
    },
  });
  function update<K extends keyof Form>(key: K, value: Form[K]) {
    setF((current) => ({ ...current, [key]: value }));
  }
  function fail(message: string, field?: string) {
    setError(message);
    if (field) setFieldErrors({ [field]: message });
    requestAnimationFrame(() =>
      document.getElementById(field ?? "form-error")?.focus(),
    );
    return false;
  }
  function validate(active: number) {
    setError("");
    setFieldErrors({});
    if (active === 0) {
      if (!f.name.trim()) return fail("Enter a job name.", "name");
      if (!f.image.trim()) return fail("Enter a container image.", "image");
      if (!f.command.trim())
        return fail("Enter the shell command to run.", "command");
    }
    if (
      active === 1 &&
      (f.cpu < 1 || f.memory < 1 || (f.vram !== "" && Number(f.vram) < 0))
    )
      return fail(
        "CPU and memory must be positive, and VRAM cannot be negative.",
        "cpu",
      );
    if (active === 2) {
      try {
        rowsToRecord(f.environment, "Environment");
        rowsToRecord(f.tags, "Tag");
      } catch (reason) {
        return fail((reason as Error).message);
      }
      if (f.regionMode === "REQUIRE" && !f.preferredRegion)
        return fail(
          "Preferred region is required in REQUIRE mode.",
          "preferredRegion",
        );
      const schedule = f.scheduledFor ? new Date(f.scheduledFor) : null,
        deadline = f.deadlineAt ? new Date(f.deadlineAt) : null;
      if (schedule && deadline && deadline <= schedule)
        return fail(
          "Deadline must be after the scheduled start.",
          "deadlineAt",
        );
    }
    return true;
  }
  function next(event: MouseEvent<HTMLButtonElement>) {
    event.preventDefault();
    if (validate(step)) setStep((current) => Math.min(3, current + 1));
  }
  function submit(event: FormEvent) {
    event.preventDefault();
    if (![0, 1, 2].every(validate)) return;
    mutation.mutate({
      name: f.name.trim(),
      image: f.image.trim(),
      command: f.command,
      environment: rowsToRecord(f.environment, "Environment"),
      tags: rowsToRecord(f.tags, "Tag"),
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
  }
  const environment = (() => {
    try {
      return rowsToRecord(f.environment, "Environment");
    } catch {
      return {};
    }
  })();
  return (
    <main className="page create-job-page">
      <header className="page-title">
        <div>
          <h1>{cloneId ? "Clone Job" : "Create Job"}</h1>
          <p>
            {cloneId
              ? "Review the copied configuration before creating a new job"
              : "Configure your job in a few simple steps"}
          </p>
        </div>
      </header>
      {cloneId && clone.isPending && (
        <div className="clone-feedback clone-feedback-loading" role="status">
          <LoaderCircle aria-hidden="true" className="spin" size={20} />
          <div>
            <strong>Preparing clone</strong>
            <span>Copying the original job configuration…</span>
          </div>
        </div>
      )}
      {clone.data && (
        <div className="clone-feedback" role="status">
          <CheckCircle2 aria-hidden="true" size={20} />
          <div>
            <strong>Cloned from {clone.data.name}</strong>
            <span>A new, unscheduled copy is ready for you to review.</span>
          </div>
        </div>
      )}
      {cloneId && clone.isError && (
        <p className="form-error" role="alert">
          The source job could not be cloned. Return to Jobs and try again.
        </p>
      )}
      {draftPrompt && (
        <section
          className="draft-prompt"
          role="dialog"
          aria-labelledby="draft-title"
        >
          <div>
            <h2 id="draft-title">Restore saved draft?</h2>
            <p>A versioned draft is available in this browser tab.</p>
          </div>
          <div className="actions">
            <button
              type="button"
              onClick={() => {
                setF(savedDraft!.form);
                setDraftPrompt(false);
              }}
            >
              Restore
            </button>
            <button
              type="button"
              onClick={() => {
                sessionStorage.removeItem(DRAFT_KEY);
                setDraftPrompt(false);
              }}
            >
              Discard
            </button>
          </div>
        </section>
      )}
      {!!clone.data?.sensitiveEnvironmentKeys.length && (
        <p className="warning" role="status">
          Sensitive environment values were omitted. Re-enter{" "}
          {clone.data.sensitiveEnvironmentKeys.join(", ")} before submission.
        </p>
      )}
      <nav className="wizard-steps" aria-label="Create job progress">
        {STEPS.map(([name, description], index) => (
          <button
            type="button"
            key={name}
            aria-current={index === step ? "step" : undefined}
            onClick={() => {
              if (index <= step || validate(step)) setStep(index);
            }}
          >
            <span>{index + 1}</span>
            <b>{name}</b>
            <small>{description}</small>
          </button>
        ))}
      </nav>
      <form className="wizard" onSubmit={submit} noValidate>
        {error && (
          <p id="form-error" tabIndex={-1} role="alert" className="form-error">
            {error}
          </p>
        )}
        {notice && (
          <p className="success-notice" role="status">
            {notice}
          </p>
        )}
        {step === 0 && (
          <section className="wizard-panel basics-panel" aria-labelledby="basics-heading">
            <div className="wizard-panel-heading">
              <h2 id="basics-heading">Basics</h2>
              <p>
                Describe the container and the exact shell command it should
                execute.
              </p>
            </div>
            <div className="form-grid basics-grid">
              <label htmlFor="name">
                Name
                <input
                  id="name"
                  maxLength={200}
                  value={f.name}
                  onChange={(e) => update("name", e.target.value)}
                />
                {fieldErrors.name && (
                  <span className="field-error">{fieldErrors.name}</span>
                )}
              </label>
              <label htmlFor="image">
                Container image
                <input
                  id="image"
                  value={f.image}
                  onChange={(e) => update("image", e.target.value)}
                />
                <small>For example alpine:3.20 or python:3.12-slim.</small>
              </label>
              <label className="wide" htmlFor="command">
                Shell command
                <textarea
                  id="command"
                  value={f.command}
                  onChange={(e) => update("command", e.target.value)}
                />
                <small>
                  PulseGrid runs this exact command through the container shell.
                </small>
              </label>
            </div>
            <EnvironmentEditor
              rows={f.environment}
              onChange={(value) => update("environment", value)}
              onError={setError}
            />
            <TagEditor
              rows={f.tags}
              onChange={(value) => update("tags", value)}
              suggestions={tagSuggestions.data?.keys}
            />
          </section>
        )}
        {step === 1 && (
          <section className="wizard-panel" aria-labelledby="resources-heading">
            <div className="wizard-panel-heading">
              <h2 id="resources-heading">Resource requirements</h2>
              <p>Define the compute and runtime resources for your job.</p>
            </div>
            <div className="form-grid resource-grid">
              <label htmlFor="cpu">
                CPU vCores
                <input
                  id="cpu"
                  type="number"
                  min="1"
                  value={f.cpu}
                  onChange={(e) => update("cpu", +e.target.value)}
                />
                <small>Number of virtual CPU cores.</small>
              </label>
              <label htmlFor="memory">
                Memory (MB)
                <input
                  id="memory"
                  type="number"
                  min="1"
                  value={f.memory}
                  onChange={(e) => update("memory", +e.target.value)}
                />
                <small>Amount of RAM in megabytes.</small>
              </label>
              <label htmlFor="vram">
                <span>
                  VRAM (MB) <em>(optional)</em>
                </span>
                <input
                  id="vram"
                  type="number"
                  min="0"
                  value={f.vram}
                  onChange={(e) => update("vram", e.target.value)}
                />
                <small>GPU memory in MB (if applicable).</small>
              </label>
              <label>
                Timeout (Seconds)
                <input
                  type="number"
                  min="1"
                  value={f.timeout}
                  onChange={(e) => update("timeout", +e.target.value)}
                />
                <small>Maximum time before job times out.</small>
              </label>
              <label>
                Priority
                <select
                  value={f.priority}
                  onChange={(e) => update("priority", +e.target.value)}
                >
                  <option value={0}>Normal</option>
                  <option value={5}>Elevated</option>
                  <option value={10}>Urgent</option>
                </select>
                <small>Higher priority jobs are scheduled first.</small>
              </label>
              <label>
                Max Retries
                <input
                  type="number"
                  min="0"
                  value={f.retries}
                  onChange={(e) => update("retries", +e.target.value)}
                />
                <small>Number of times to retry on failure.</small>
              </label>
              <label>
                Region Mode
                <select
                  value={f.regionMode}
                  onChange={(e) => {
                    update("regionMode", e.target.value);
                    if (e.target.value === "ANY") update("preferredRegion", "");
                  }}
                >
                  <option value="ANY">Any</option>
                  <option value="PREFER">Preferred</option>
                  <option value="REQUIRE">Required</option>
                </select>
                <small>How strictly to use the preferred region.</small>
              </label>
              <label htmlFor="preferredRegion">
                Preferred Region
                <select
                  id="preferredRegion"
                  disabled={f.regionMode === "ANY"}
                  value={f.preferredRegion}
                  onChange={(e) => update("preferredRegion", e.target.value)}
                >
                  <option value="">Select a region</option>
                  {clusters.data?.map((cluster) => (
                    <option key={cluster.region}>{cluster.region}</option>
                  ))}
                </select>
                <small>Preferred region for execution.</small>
              </label>
            </div>
            <details className="advanced-settings">
              <summary>
                <SettingsIcon size={20} />
                <span>
                  <b>
                    Advanced settings <em>(optional)</em>
                  </b>
                  <small>
                    Fine-tune runtime estimation and scheduling options
                  </small>
                </span>
                <ChevronDown size={18} />
              </summary>
              <div className="form-grid">
                <label htmlFor="estimate">
                  Estimated runtime (seconds)
                  <input
                    id="estimate"
                    type="number"
                    min="1"
                    value={f.estimate}
                    onChange={(e) => update("estimate", e.target.value)}
                  />
                </label>
              </div>
            </details>
          </section>
        )}
        {step === 2 && (
          <section className="wizard-panel execution-panel" aria-labelledby="execution-heading">
            <div className="wizard-panel-heading">
              <h2 id="execution-heading">Execution</h2>
              <p>Set scheduling behavior for the job.</p>
            </div>
            <div className="form-grid execution-grid">
              <label>
                Schedule
                <input
                  type="datetime-local"
                  value={f.scheduledFor}
                  onChange={(e) => update("scheduledFor", e.target.value)}
                />
              </label>
              <label htmlFor="deadlineAt">
                Deadline
                <input
                  id="deadlineAt"
                  type="datetime-local"
                  value={f.deadlineAt}
                  onChange={(e) => update("deadlineAt", e.target.value)}
                />
              </label>
            </div>
          </section>
        )}
        {step === 3 && (
          <section
            className="wizard-panel review-panel"
            aria-labelledby="review-heading"
          >
            <div className="wizard-panel-heading">
              <h2 id="review-heading">Review and submit</h2>
              <p>Confirm the exact workload and scheduling contract.</p>
            </div>
            <div className="review-grid">
              <section>
                <h3>Basics</h3>
                <dl>
                  <dt>Name</dt>
                  <dd>{f.name}</dd>
                  <dt>Container image</dt>
                  <dd>
                    <code>{f.image}</code>
                  </dd>
                  <dt>Shell command</dt>
                  <dd>
                    <code>{f.command}</code>
                  </dd>
                </dl>
              </section>
              <section>
                <h3>Resources</h3>
                <dl>
                  <dt>CPU</dt>
                  <dd>{f.cpu} vCores</dd>
                  <dt>Memory</dt>
                  <dd>{f.memory} MB</dd>
                  <dt>VRAM</dt>
                  <dd>{f.vram || "None"}</dd>
                </dl>
              </section>
              <section>
                <h3>Execution</h3>
                <dl>
                  <dt>Region</dt>
                  <dd>
                    {f.regionMode}
                    {f.preferredRegion ? ` · ${f.preferredRegion}` : ""}
                  </dd>
                  <dt>Timeout</dt>
                  <dd>{f.timeout}s</dd>
                  <dt>Retries</dt>
                  <dd>{f.retries}</dd>
                </dl>
              </section>
              <section>
                <h3>Environment</h3>
                {Object.keys(environment).length ? (
                  <ul className="review-list">
                    {Object.entries(environment).map(([key, value]) => (
                      <li key={key}>
                        <code>{key}</code>
                        <span>{isLikelySecret(key) ? "••••••••" : value}</span>
                      </li>
                    ))}
                  </ul>
                ) : (
                  <p>None</p>
                )}
              </section>
            </div>
          </section>
        )}
        <footer className="wizard-actions">
          <button
            type="button"
            onClick={() => setStep((current) => Math.max(0, current - 1))}
            disabled={step === 0}
          >
            <ArrowLeft size={17} />
            Back
          </button>
          <span />
          <button
            type="button"
            onClick={() => {
              sessionStorage.setItem(
                DRAFT_KEY,
                JSON.stringify({ version: 2, form: f } satisfies Draft),
              );
              setNotice("Draft saved in this browser tab.");
              setError("");
            }}
          >
            <Save size={17} />
            Save draft
          </button>
          {step < 3 ? (
            <button
              className="button"
              key="next-step"
              type="button"
              onClick={next}
            >
              Next
              <ArrowRight size={17} />
            </button>
          ) : (
            <button
              className="button"
              key="submit-job"
              type="submit"
              disabled={mutation.isPending}
            >
              {mutation.isPending ? "Submitting…" : "Submit job"}
              <ArrowRight size={17} />
            </button>
          )}
        </footer>
      </form>
    </main>
  );
}
