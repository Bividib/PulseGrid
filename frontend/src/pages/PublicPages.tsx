import {
  Activity,
  ArrowRight,
  BarChart3,
  BrainCircuit,
  CheckCircle2,
  CircleSlash2,
  Cpu,
  Database,
  Eye,
  EyeOff,
  FileText,
  Globe2,
  HardDrive,
  History,
  LineChart,
  LockKeyhole,
  Mail,
  MapPin,
  Network,
  Orbit,
  Package,
  Search,
  Server,
  ShieldCheck,
  SlidersHorizontal,
  Sparkles,
  Workflow,
  XCircle,
} from "lucide-react";
import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import { FaGithub } from "react-icons/fa6";
import { FcGoogle } from "react-icons/fc";
import {
  SiDocker,
  SiFlyway,
  SiOpenjdk,
  SiPostgresql,
  SiPrometheus,
  SiReact,
  SiSpringboot,
  SiTypescript,
} from "react-icons/si";
import { Link, Navigate, useLocation, useNavigate } from "react-router-dom";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { authApi } from "../api/auth";
import { ApiError } from "../api/client";
import { qk } from "../lib/queryKeys";
import { useAuth } from "../auth/AuthProvider";

function Brand({ compact = false }: { compact?: boolean }) {
  return (
    <Link className={`public-brand${compact ? " compact" : ""}`} to="/">
      <span className="public-brand-grid" aria-hidden="true">
        {Array.from({ length: 9 }, (_, index) => <i key={index} />)}
      </span>
      <span>PulseGrid</span>
    </Link>
  );
}

function Reveal({
  children,
  className = "",
  delay = 0,
}: {
  children: ReactNode;
  className?: string;
  delay?: number;
}) {
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const element = ref.current;
    if (!element) return;
    if (!("IntersectionObserver" in window)) {
      element.classList.add("is-visible");
      return;
    }
    const observer = new IntersectionObserver(
      ([entry]) => {
        if (entry.isIntersecting) {
          element.classList.add("is-visible");
          observer.disconnect();
        }
      },
      { threshold: 0.12 },
    );
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  return (
    <div
      ref={ref}
      className={`reveal ${className}`}
      style={{ transitionDelay: `${delay}ms` }}
    >
      {children}
    </div>
  );
}

const features = [
  { icon: Search, title: "Search and inspection", text: "Find owner-scoped jobs and inspect truthful shared topology." },
  { icon: Workflow, title: "Realtime visibility", text: "Use live events to refresh authoritative REST snapshots." },
  { icon: LineChart, title: "Lifecycle insight", text: "Review attempts, timings, outcomes, and bounded logs." },
  { icon: History, title: "History you can trust", text: "No fabricated operational data or demo fallback on failure." },
];

const policies = [
  { icon: Server, title: "FIFO", text: "Predictable arrival-order scheduling.", tone: "navy" },
  { icon: Sparkles, title: "Priority with aging", text: "Raise older work without allowing starvation.", tone: "blue" },
  { icon: LineChart, title: "Shortest-job-first", text: "Prefer estimated shorter work with a stable fallback.", tone: "blue" },
  { icon: Activity, title: "Deadline / least-slack", text: "Prioritize the most time-constrained eligible work.", tone: "green" },
  { icon: SlidersHorizontal, title: "Best-fit and spread", text: "Choose compact or distributed worker placement.", tone: "navy" },
  { icon: BrainCircuit, title: "Adaptive/ML — future work", text: "Explicitly reserved for future benchmark-driven work.", tone: "green" },
];

const technologies = [
  { name: "Java 21", icon: SiOpenjdk, color: "#e76f00" },
  { name: "Spring Boot", icon: SiSpringboot, color: "#6db33f" },
  { name: "PostgreSQL", icon: SiPostgresql, color: "#4169e1" },
  { name: "Solace PubSub+", icon: Network, color: "#7d4cdb" },
  { name: "React", icon: SiReact, color: "#149eca" },
  { name: "TypeScript", icon: SiTypescript, color: "#3178c6" },
  { name: "Docker", icon: SiDocker, color: "#2496ed" },
  { name: "Flyway", icon: SiFlyway, color: "#cc0200" },
  { name: "Micrometer", icon: SiPrometheus, color: "#e6522c" },
];

export function LandingPage() {
  return (
    <div className="public-page landing-page">
      <header className="landing-nav">
        <Brand />
        <nav aria-label="Public navigation">
          <Link className="public-secondary small" to="/signin">Sign in</Link>
          <Link className="public-primary small" to="/register">Get started</Link>
        </nav>
      </header>

      <main>
        <section className="landing-hero public-container">
          <Reveal className="hero-copy">
            <span className="public-eyebrow"><i />A personal distributed-systems project</span>
            <h1>Personal distributed job scheduling, built for learning and experimentation.</h1>
            <p>Route trusted containerized jobs across local regions and workers, monitor lifecycle state in real time, and recover from failures with durable history.</p>
            <div className="hero-checks">
              {["Built for learning", "Open-source friendly", "Local-first operation"].map((item) => (
                <span key={item}><CheckCircle2 size={17} />{item}</span>
              ))}
            </div>
            <div className="hero-actions">
              <Link className="public-primary" to="/register">Explore PulseGrid <ArrowRight size={17} /></Link>
              <Link className="public-secondary" to="/signin">Open dashboard</Link>
            </div>
          </Reveal>
          <Reveal className="hero-product" delay={120}>
            <DashboardPreview />
          </Reveal>
        </section>

        <section className="public-container landing-section features-section" aria-labelledby="features-heading">
          <Reveal className="section-heading-row">
            <div><span className="section-kicker">Operational clarity</span><h2 id="features-heading">Understand every run.</h2></div>
            <p>Inspect durable state without hiding failures behind placeholder data.</p>
          </Reveal>
          <div className="feature-grid">
            {features.map((feature, index) => {
              const Icon = feature.icon;
              return (
                <Reveal key={feature.title} className="landing-card feature-card" delay={index * 70}>
                  <span className="feature-icon"><Icon size={27} /></span>
                  <div><h3>{feature.title}</h3><p>{feature.text}</p></div>
                </Reveal>
              );
            })}
          </div>
        </section>

        <section className="public-container landing-section strategies-section" aria-labelledby="policies-heading">
          <Reveal className="section-heading-row">
            <div><span className="section-kicker">Scheduling policies</span><h2 id="policies-heading">Experiment with deterministic strategies.</h2></div>
            <p>Keep FIFO as the baseline, then compare policy behavior without overstating future adaptive scheduling.</p>
          </Reveal>
          <div className="strategy-grid policy-grid">
            {policies.map((policy, index) => {
              const Icon = policy.icon;
              return (
                <Reveal key={policy.title} className="landing-card strategy-card" delay={index * 65}>
                  <span className={`strategy-icon ${policy.tone}`}><Icon size={26} /></span>
                  <div><h3>{policy.title}</h3><p>{policy.text}</p></div>
                </Reveal>
              );
            })}
          </div>
        </section>

        <section className="flow-band">
          <div className="public-container">
            <Reveal className="flow-heading">
              <div><span className="section-kicker">Conceptual system map</span><h2>See how work moves through PulseGrid.</h2></div>
              <p>This animated illustration explains the topology; authenticated screens show live PostgreSQL-backed state.</p>
            </Reveal>
            <Reveal className="flow-stage" delay={100}><FlowDiagram /></Reveal>
          </div>
        </section>

        <section className="technology-section landing-section">
          <Reveal className="public-container technology-heading">
            <span className="section-kicker">Technology stack</span>
            <h2>Built from practical distributed-systems tools.</h2>
            <p>Durable data, reliable messaging, container execution, browser observability, and focused operational APIs.</p>
          </Reveal>
          <div className="tech-marquee" aria-label="PulseGrid technology stack">
            <div className="tech-track">
              {[...technologies, ...technologies].map((technology, index) => {
                const Icon = technology.icon;
                return <span key={`${technology.name}-${index}`}><Icon aria-hidden="true" size={25} style={{ color: technology.color }} />{technology.name}</span>;
              })}
            </div>
          </div>
        </section>

        <section className="public-container landing-section">
          <Reveal className="landing-cta">
            <span className="cta-icon"><Orbit size={30} /></span>
            <div><h2>Ready to explore distributed scheduling?</h2><p>Create a local account and run a trusted example workload.</p></div>
            <Link className="public-primary" to="/register">Get started <ArrowRight size={17} /></Link>
          </Reveal>
        </section>
      </main>

      <footer className="landing-footer">
        <div className="public-container"><Brand compact /><p>A personal project exploring distributed job scheduling.</p><span>© 2026 PulseGrid</span></div>
      </footer>
    </div>
  );
}

function DashboardPreview() {
  const jobs = [
    ["dataset-prep", "RUNNING", "eu", "1", "2m ago", "6m 12s"],
    ["model-training", "QUEUED", "am", "2", "5m ago", "—"],
    ["report-generation", "SUCCEEDED", "eu", "2", "18m ago", "2m 31s"],
    ["failure-probe", "FAILED", "am", "3", "25m ago", "1m 05s"],
  ];
  return (
    <div className="dashboard-preview" aria-label="Illustrative dashboard preview">
      <aside>
        <Brand compact />
        {['Overview', 'Jobs', 'Clusters', 'Workers', 'History', 'Settings'].map((item, index) => <span className={index === 1 ? "active" : ""} key={item}><i />{item}</span>)}
        <small><b />Illustrative preview</small>
      </aside>
      <div className="preview-main">
        <header><div><strong>Jobs</strong><span>Example interface — not live system state</span></div><small><i />Local</small><b>PG</b></header>
        <div className="preview-filters"><span><Search size={12} />Search jobs…</span><button>All</button><button>Status</button><button>Region</button></div>
        <div className="preview-table">
          <div className="preview-row head"><span>Name</span><span>Status</span><span>Region</span><span>Priority</span><span>Created</span><span>Duration</span></div>
          {jobs.map((job) => (
            <div className="preview-row" key={job[0]}>
              <span><i className="cube" /><b>{job[0]}</b></span>
              <span><em className={`preview-status ${job[1].toLowerCase()}`}>{job[1]}</em></span>
              {job.slice(2).map((value, index) => <span key={`${job[0]}-${index}`}>{value}</span>)}
            </div>
          ))}
        </div>
        <footer>Illustrative records <span>REST snapshots + realtime refresh</span></footer>
      </div>
    </div>
  );
}

function FlowDiagram() {
  const jobs = [
    { name: "dataset-prep", icon: Database, state: "Running" },
    { name: "model-training", icon: BrainCircuit, state: "Queued" },
    { name: "nightly-backup", icon: HardDrive, state: "Scheduled" },
    { name: "report", icon: FileText, state: "Running" },
  ];
  return (
    <div className="flow-diagram">
      <div className="flow-metrics">
        <span><Workflow size={18} /><b>Jobs</b><small>durable submissions</small></span>
        <span><Globe2 size={18} /><b>Regions</b><small>routing boundaries</small></span>
        <span><Server size={18} /><b>Workers</b><small>fresh capacity</small></span>
        <span><BarChart3 size={18} /><b>Outcomes</b><small>recorded history</small></span>
      </div>
      <div className="flow-columns">
        <div className="flow-column jobs">
          <header><Package size={17} /><strong>Jobs</strong></header>
          {jobs.map((job) => { const Icon = job.icon; return <div className="flow-item job-item" key={job.name}><span className="flow-item-icon"><Icon size={15} /></span><b>{job.name}</b><small className={`job-state ${job.state.toLowerCase()}`}>{job.state}</small></div>; })}
        </div>
        <FlowConnections count={5} />
        <div className="flow-column regions">
          <header><MapPin size={17} /><strong>Regions</strong></header>
          {[['EU', 'eu'], ['AM', 'am']].map(([code, name]) => <div className="flow-item region-item" key={name}><span className="region-code">{code}</span><div><b>{name}</b><small>eligible worker pool</small></div></div>)}
        </div>
        <FlowConnections count={4} />
        <div className="flow-column workers">
          <header><Cpu size={17} /><strong>Workers</strong></header>
          {[['worker-eu-a', 72], ['worker-eu-b', 46], ['worker-am-a', 61]].map(([name, utilization]) => <div className="flow-item worker-item" key={name}><span className="flow-item-icon"><Server size={15} /></span><div><b>{name}</b><span className="utilization"><i style={{ width: `${utilization}%` }} /></span></div><small>{utilization}%</small></div>)}
        </div>
        <FlowConnections className="third" count={4} />
        <div className="flow-column outcomes">
          <header><BarChart3 size={17} /><strong>Outcomes</strong></header>
          <div className="flow-item outcome-item success"><CheckCircle2 size={16} /><span>Succeeded</span></div>
          <div className="flow-item outcome-item failed"><XCircle size={16} /><span>Failed</span></div>
          <div className="flow-item outcome-item cancelled"><CircleSlash2 size={16} /><span>Cancelled</span></div>
        </div>
      </div>
    </div>
  );
}

function FlowConnections({ count, className = "" }: { count: number; className?: string }) {
  const paths = Array.from({ length: count }, (_, index) => {
    const y = 32 + index * (126 / Math.max(count - 1, 1));
    return `M -4 ${y} C 42 ${y - 18}, 112 ${y - 18}, 164 ${y}`;
  });
  return (
    <div className={`flow-lines ${className}`} aria-hidden="true">
      <svg viewBox="0 0 160 190" preserveAspectRatio="none">
        {paths.map((path, index) => <path className={`flow-path path-${index}`} d={path} key={`line-${index}`} />)}
        {paths.slice(0, 4).map((path, index) => <circle className="flow-packet" r="4.5" key={`packet-${index}`}><animateMotion begin={`${index * -0.9}s`} dur={`${3.7 + index * 0.38}s`} path={path} repeatCount="indefinite" /></circle>)}
      </svg>
    </div>
  );
}

const authBenefits = [
  { icon: Network, title: "Distributed by design", text: "Route work across regional worker pools with explicit policies." },
  { icon: Activity, title: "Clear visibility", text: "Track lifecycle state through durable snapshots and live refresh." },
  { icon: ShieldCheck, title: "Owner-scoped access", text: "Authenticated users inspect only their own job data." },
];

function AuthForm({ register }: { register: boolean }) {
  const nav = useNavigate();
  const location = useLocation();
  const queryClient = useQueryClient();
  const { user, loading } = useAuth();
  const options = useQuery({ queryKey: qk.options, queryFn: authApi.options });
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [show, setShow] = useState(false);
  const [error, setError] = useState("");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitting, setSubmitting] = useState(false);
  const oauthError = new URLSearchParams(location.search).get("oauthError");
  const oauthErrorMessage = oauthError ? oauthErrorMessages[oauthError] ?? oauthErrorMessages.authentication_failed : "";

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (submitting) return;
    setError("");
    setFieldErrors({});
    if (register && password !== confirm) {
      setError("Passwords do not match.");
      return;
    }
    setSubmitting(true);
    try {
      const currentUser = register
        ? await authApi.register(name, email, password)
        : await authApi.login(email, password);
      queryClient.setQueryData(qk.me, currentUser);
      const from = (location.state as { from?: string } | null)?.from;
      nav(from?.startsWith("/") ? from : "/jobs", { replace: true });
    } catch (caught) {
      if (caught instanceof ApiError) {
        setError(caught.message);
        setFieldErrors(caught.body.fieldErrors ?? {});
      } else {
        setError("Authentication failed. Please try again.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  if (loading) return <main className="state"><p>Checking your session…</p></main>;
  if (user) return <Navigate to="/jobs" replace />;

  return (
    <div className={`public-page auth-page ${register ? "register-page" : "signin-page"}`}>
      <header className="auth-topbar"><Brand /></header>
      <main className="auth-layout public-container">
        <Reveal className="auth-story">
          <span className="public-eyebrow"><i />Local-first orchestration</span>
          <h1>{register ? <>Create your<br />PulseGrid account</> : <>Welcome back<br />to PulseGrid</>}</h1>
          <p>{register ? "Create a local account to submit trusted workloads and explore distributed scheduling." : "Sign in to inspect your jobs, topology, lifecycle history, and bounded logs."}</p>
          <div className="auth-benefit-list">
            {authBenefits.map((benefit) => { const Icon = benefit.icon; return <div className="auth-benefit" key={benefit.title}><span><Icon size={24} /></span><div><h3>{benefit.title}</h3><p>{benefit.text}</p></div></div>; })}
          </div>
        </Reveal>

        <Reveal className="auth-card" delay={100}>
          <form onSubmit={submit}>
            <div className="auth-card-brand"><Brand compact /></div>
            <div className="auth-card-heading">
              <h2>{register ? "Create your account" : "Sign in to your account"}</h2>
              <p>{register ? "Start with a local PulseGrid identity." : "Enter your credentials to access the dashboard."}</p>
            </div>
            {(error || oauthErrorMessage) && <p className="form-error auth-alert" role="alert">{error || oauthErrorMessage}</p>}
            {register && <AuthField label="Display name" icon={<ShieldCheck size={18} />} error={fieldErrors.displayName}><input required maxLength={100} value={name} disabled={submitting} aria-invalid={Boolean(fieldErrors.displayName)} autoComplete="name" onChange={(event) => setName(event.target.value)} /></AuthField>}
            <AuthField label="Email address" icon={<Mail size={18} />} error={fieldErrors.email}><input required type="email" value={email} disabled={submitting} aria-invalid={Boolean(fieldErrors.email)} autoComplete="email" onChange={(event) => setEmail(event.target.value)} /></AuthField>
            <AuthField label="Password" icon={<LockKeyhole size={18} />} error={fieldErrors.password} action={<button type="button" aria-label={show ? "Hide password" : "Show password"} disabled={submitting} onClick={() => setShow(!show)}>{show ? <EyeOff size={18} /> : <Eye size={18} />}</button>}><input required minLength={8} maxLength={72} type={show ? "text" : "password"} value={password} disabled={submitting} aria-invalid={Boolean(fieldErrors.password)} autoComplete={register ? "new-password" : "current-password"} onChange={(event) => setPassword(event.target.value)} /></AuthField>
            {register && <AuthField label="Confirm password" icon={<LockKeyhole size={18} />}><input required type="password" value={confirm} disabled={submitting} autoComplete="new-password" onChange={(event) => setConfirm(event.target.value)} /></AuthField>}
            <button className="public-primary auth-submit" type="submit" disabled={submitting}>{submitting ? "Please wait…" : register ? "Create account" : "Sign in"}</button>

            {(options.data?.google || options.data?.github) && <div className="social-divider"><i /><span>or continue with</span><i /></div>}
            <div className={options.data?.google && options.data?.github ? "social-grid" : "social-stack"}>
              {options.data?.google && <a className="social-button" href="/oauth2/authorization/google"><FcGoogle aria-hidden="true" size={20} />Continue with Google</a>}
              {options.data?.github && <a className="social-button" href="/oauth2/authorization/github"><FaGithub aria-hidden="true" size={20} />Continue with GitHub</a>}
            </div>
            <p className="auth-switch">{register ? <>Already have an account? <Link to="/signin">Sign in</Link></> : options.data?.registration ? <>New to PulseGrid? <Link to="/register">Create an account</Link></> : null}</p>
          </form>
        </Reveal>
      </main>
      <footer className="auth-footer"><div className="public-container"><span /><nav><Link to="/">Project overview</Link><i /><span>OAuth optional</span></nav><small>Local-first · trusted workloads only</small></div></footer>
    </div>
  );
}

const oauthErrorMessages: Record<string, string> = {
  authentication_failed: "OAuth sign-in could not be completed. Please try again.",
  unverified_email: "Your OAuth provider must supply a verified email address.",
  provider_unavailable: "The OAuth provider could not be reached. Please try again shortly.",
  identity_conflict: "This OAuth identity could not be linked safely. Sign in another way or use a different account.",
  invalid_identity: "The OAuth provider returned an invalid identity. Please try another account.",
  unexpected_error: "OAuth sign-in encountered an unexpected error. Please try again.",
};

function AuthField({ label, icon, error, action, children }: { label: string; icon: ReactNode; error?: string; action?: ReactNode; children: ReactNode }) {
  return <label className="auth-field"><span>{label}</span><div>{icon}{children}{action}</div>{error && <small className="field-error">{error}</small>}</label>;
}

export const SignInPage = () => <AuthForm register={false} />;
export const RegisterPage = () => <AuthForm register />;

export function AuthCallbackPage() {
  const { user, loading } = useAuth();
  if (loading) return <main className="state"><p>Completing authentication…</p></main>;
  if (user) return <Navigate to="/jobs" replace />;
  return <main className="state"><h1>Authentication could not be completed</h1><p>Return to sign in and try again.</p><Link className="button" to="/signin">Back to sign in</Link></main>;
}
