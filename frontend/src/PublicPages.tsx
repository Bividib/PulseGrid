import {
  Activity,
  ArrowRight,
  BarChart3,
  BrainCircuit,
  Check,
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
  User,
  Workflow,
  XCircle,
} from "lucide-react";
import { FormEvent, ReactNode, useEffect, useRef, useState } from "react";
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
import "./PublicPages.css";

type PublicRoute = "landing" | "signin" | "register";

export function publicRouteFromHash(): PublicRoute | null {
  const route = window.location.hash.replace(/^#\/?/, "").toLowerCase();
  if (!route || route === "landing" || route === "home") return "landing";
  if (route === "signin" || route === "login") return "signin";
  if (route === "register" || route === "signup") return "register";
  return null;
}

export function goPublic(route: PublicRoute) {
  window.location.hash = route === "landing" ? "/" : `/${route}`;
}

function Brand({ compact = false }: { compact?: boolean }) {
  return (
    <button className={`public-brand${compact ? " compact" : ""}`} onClick={() => goPublic("landing")}>
      <span className="public-brand-grid">{Array.from({ length: 9 }, (_, index) => <i key={index} />)}</span>
      <span>PulseGrid</span>
    </button>
  );
}

function Reveal({ children, className = "", delay = 0 }: { children: ReactNode; className?: string; delay?: number }) {
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const element = ref.current;
    if (!element) return;
    const observer = new IntersectionObserver(
      ([entry]) => {
        if (entry.isIntersecting) {
          element.classList.add("is-visible");
          observer.disconnect();
        }
      },
      { threshold: 0.16 }
    );
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  return <div ref={ref} className={`reveal ${className}`} style={{ transitionDelay: `${delay}ms` }}>{children}</div>;
}

const featureCards = [
  { icon: Search, title: "Search & inspect", text: "Find jobs instantly and filter by status, priority, region, cluster, and more." },
  { icon: Workflow, title: "Real-time visibility", text: "Track live progress, review logs, and understand what is happening." },
  { icon: LineChart, title: "Metrics & insights", text: "Monitor performance, throughput, reliability, and resource utilization." },
  { icon: History, title: "History you can trust", text: "Review past runs, compare attempts, and recover with confidence." },
];

const policies = [
  { icon: Server, title: "FIFO", text: "First in, first out. Simple and predictable.", tone: "navy" },
  { icon: Sparkles, title: "Priority-based", text: "Run high-priority jobs first for critical workloads.", tone: "blue" },
  { icon: SlidersHorizontal, title: "Best-fit", text: "Place jobs on the best-suited worker for efficiency.", tone: "blue" },
  { icon: BrainCircuit, title: "Adaptive (ML)", text: "Scheduling that learns from runtime and failure signals.", tone: "green" },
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
        <nav>
          <button onClick={() => goPublic("signin")}>Sign in</button>
          <button className="public-primary small" onClick={() => goPublic("register")}>Get started</button>
        </nav>
      </header>

      <main>
        <section className="landing-hero public-container">
          <Reveal className="hero-copy">
            <span className="public-eyebrow"><i />A personal project</span>
            <h1>Personal distributed job scheduling, built for learning and experimentation.</h1>
            <p>Route containerized jobs across regions and workers, monitor progress in real time, review history, and recover from failures with confidence.</p>
            <div className="hero-checks">
              {["Built for learning", "Open source friendly", "Local first by default"].map((item) => (
                <span key={item}><CheckCircle2 size={17} />{item}</span>
              ))}
            </div>
            <div className="hero-actions">
              <button className="public-primary" onClick={() => goPublic("register")}>Explore PulseGrid <ArrowRight size={17} /></button>
              <button className="public-secondary" onClick={() => { window.location.hash = "/jobs"; }}>Open dashboard</button>
            </div>
          </Reveal>
          <Reveal className="hero-product" delay={120}>
            <DashboardPreview />
          </Reveal>
        </section>

        <section className="public-container landing-section features-section">
          <div className="feature-grid">
            {featureCards.map((feature, index) => {
              const Icon = feature.icon;
              return (
                <Reveal key={feature.title} className="landing-card feature-card" delay={index * 70}>
                  <span className="feature-icon"><Icon size={28} /></span>
                  <div><h3>{feature.title}</h3><p>{feature.text}</p></div>
                </Reveal>
              );
            })}
          </div>
        </section>

        <section className="public-container landing-section strategies-section">
          <Reveal className="section-heading-row">
            <div><span className="section-kicker">Scheduling strategies</span><h2>Choose the policy that fits the workload.</h2></div>
            <p>Start predictable, then experiment with smarter placement as PulseGrid gathers useful runtime signals.</p>
          </Reveal>
          <div className="strategy-grid">
            {policies.map((policy, index) => {
              const Icon = policy.icon;
              return (
                <Reveal key={policy.title} className="landing-card strategy-card" delay={index * 80}>
                  <span className={`strategy-icon ${policy.tone}`}><Icon size={27} /></span>
                  <div><h3>{policy.title}</h3><p>{policy.text}</p></div>
                </Reveal>
              );
            })}
          </div>
        </section>

        <section className="flow-band">
          <div className="public-container">
            <Reveal className="flow-heading">
              <div><span className="section-kicker">Live system map</span><h2>See how jobs flow and where they run.</h2></div>
              <p>Understand placement decisions, resource ownership, and runtime outcomes at a glance.</p>
            </Reveal>
            <Reveal className="flow-stage" delay={100}>
              <FlowDiagram />
            </Reveal>
          </div>
        </section>

        <section className="technology-section landing-section">
          <Reveal className="public-container technology-heading">
            <span className="section-kicker">Technology stack</span>
            <h2>Built from tools used in real distributed systems.</h2>
            <p>A practical stack for learning scheduling, reliable messaging, durable state, observability, and container execution.</p>
          </Reveal>
          <div className="tech-marquee" aria-label="PulseGrid technology stack">
            <div className="tech-track">
              {[...technologies, ...technologies].map((tech, index) => {
                const Icon = tech.icon;
                return <span key={`${tech.name}-${index}`}><Icon size={25} style={{ color: tech.color }} />{tech.name}</span>;
              })}
            </div>
          </div>
        </section>

        <section className="public-container landing-section">
          <Reveal className="landing-cta">
            <span className="cta-icon"><Orbit size={30} /></span>
            <div><h2>Ready to explore distributed job scheduling?</h2><p>Start a local environment and begin experimenting in minutes.</p></div>
            <button className="public-primary" onClick={() => goPublic("register")}>Get started <ArrowRight size={17} /></button>
          </Reveal>
        </section>
      </main>

      <footer className="landing-footer">
        <div className="public-container"><Brand compact /><p>PulseGrid is a personal project exploring distributed job scheduling.</p><span>© 2026 PulseGrid</span></div>
      </footer>
    </div>
  );
}

function DashboardPreview() {
  const previewJobs = [
    ["dataset-prep-job", "RUNNING", "us-west-1", "1", "2m ago", "6m 12s"],
    ["model-training", "QUEUED", "eu-west-1", "2", "5m ago", "—"],
    ["nightly-backup", "RUNNING", "us-east-1", "1", "12m ago", "20m 45s"],
    ["report-generation", "SUCCEEDED", "ap-southeast-1", "2", "18m ago", "2m 31s"],
    ["video-processing", "FAILED", "ap-northeast-1", "3", "25m ago", "1m 05s"],
  ];
  return (
    <div className="dashboard-preview">
      <aside>
        <Brand compact />
        {["Overview", "Jobs", "Clusters", "Workers", "Activity", "Settings"].map((item, index) => <span className={index === 1 ? "active" : ""} key={item}><i />{item}</span>)}
        <small><b />Local mode <em>Connected</em></small>
      </aside>
      <div className="preview-main">
        <header><div><strong>Jobs</strong><span>Manage and monitor your distributed jobs</span></div><small><i />Local</small><b>AP</b></header>
        <div className="preview-filters"><span><Search size={12} />Search jobs...</span><button>All</button><button>Status</button><button>Priority</button><button>Region</button></div>
        <div className="preview-table">
          <div className="preview-row head"><span>Name</span><span>Status</span><span>Region</span><span>Priority</span><span>Created</span><span>Duration</span></div>
          {previewJobs.map((job) => (
            <div className="preview-row" key={job[0]}>
              <span><i className="cube" /><b>{job[0]}</b></span>
              <span><em className={`preview-status ${job[1].toLowerCase()}`}>{job[1]}</em></span>
              <span>{job[2]}</span><span>{job[3]}</span><span>{job[4]}</span><span>{job[5]}</span>
            </div>
          ))}
        </div>
        <footer>Showing 1 to 5 of 5 jobs <span>10 / page</span></footer>
      </div>
    </div>
  );
}

function FlowDiagram() {
  const jobs = [
    { name: "dataset-prep-job", icon: Database, state: "Running" },
    { name: "model-training", icon: BrainCircuit, state: "Running" },
    { name: "nightly-backup", icon: HardDrive, state: "Queued" },
    { name: "report-generation", icon: FileText, state: "Scheduled" },
  ];
  const regions = [
    { code: "US", name: "us-west-1", workers: 7 },
    { code: "EU", name: "eu-west-1", workers: 7 },
    { code: "SG", name: "ap-southeast-1", workers: 13 },
  ];
  const workers = [
    { name: "worker-07", utilization: 82 },
    { name: "worker-03", utilization: 67 },
    { name: "worker-11", utilization: 47 },
  ];

  return (
    <div className="flow-diagram">
      <div className="flow-metrics">
        <span><Workflow size={18} /><b>24</b><small>Jobs running</small></span>
        <span><Globe2 size={18} /><b>3</b><small>Regions</small></span>
        <span><Server size={18} /><b>27</b><small>Workers</small></span>
        <span><BarChart3 size={18} /><b>99.98%</b><small>Success</small></span>
      </div>
      <div className="flow-columns">
        <div className="flow-column jobs">
          <header><Package size={17} /><strong>Jobs</strong></header>
          {jobs.map((job) => {
            const Icon = job.icon;
            return (
              <div className="flow-item job-item" key={job.name}>
                <span className="flow-item-icon"><Icon size={15} /></span>
                <b>{job.name}</b>
                <small className={`job-state ${job.state.toLowerCase()}`}>{job.state}</small>
              </div>
            );
          })}
        </div>
        <FlowConnections count={6} />
        <div className="flow-column regions">
          <header><MapPin size={17} /><strong>Regions</strong></header>
          {regions.map((region) => (
            <div className="flow-item region-item" key={region.name}>
              <span className="region-code">{region.code}</span>
              <div><b>{region.name}</b><small>{region.workers} workers available</small></div>
            </div>
          ))}
        </div>
        <FlowConnections count={5} />
        <div className="flow-column workers">
          <header><Cpu size={17} /><strong>Workers</strong></header>
          {workers.map((worker) => (
            <div className="flow-item worker-item" key={worker.name}>
              <span className="flow-item-icon"><Server size={15} /></span>
              <div>
                <b>{worker.name}</b>
                <span className="utilization"><i style={{ width: `${worker.utilization}%` }} /></span>
              </div>
              <small>{worker.utilization}%</small>
            </div>
          ))}
          <div className="flow-more">+24 additional workers</div>
        </div>
        <FlowConnections className="third" count={4} />
        <div className="flow-column outcomes">
          <header><BarChart3 size={17} /><strong>Outcomes</strong></header>
          <div className="flow-item outcome-item success"><CheckCircle2 size={16} /><b>16</b><span>Succeeded</span></div>
          <div className="flow-item outcome-item failed"><XCircle size={16} /><b>0</b><span>Failed</span></div>
          <div className="flow-item outcome-item cancelled"><CircleSlash2 size={16} /><b>0</b><span>Cancelled</span></div>
        </div>
      </div>
    </div>
  );
}

function FlowConnections({ count, className = "" }: { count: number; className?: string }) {
  const paths = Array.from({ length: count }, (_, index) => {
    const y = count === 6 ? 25 + index * 28 : 38 + index * (114 / Math.max(count - 1, 1));
    return `M -4 ${y} C 42 ${y - 18}, 112 ${y - 18}, 164 ${y}`;
  });

  return (
    <div className={`flow-lines ${className}`} aria-hidden="true">
      <svg viewBox="0 0 160 190" preserveAspectRatio="none">
        {paths.map((path, index) => <path className={`flow-path path-${index}`} d={path} key={`line-${index}`} />)}
        {paths.slice(0, Math.min(count, 5)).map((path, index) => (
          <circle className="flow-packet" r="4.5" key={`packet-${index}`}>
            <animateMotion
              begin={`${index * -0.9}s`}
              dur={`${3.7 + index * 0.38}s`}
              path={path}
              repeatCount="indefinite"
            />
          </circle>
        ))}
      </svg>
    </div>
  );
}

const authBenefits = [
  { icon: Network, title: "Distributed by design", text: "Schedule and run jobs across regions and clusters with confidence." },
  { icon: Activity, title: "Clear visibility", text: "Track progress in real time and resolve issues faster." },
  { icon: ShieldCheck, title: "Built for reliability", text: "Automate recovery and keep workloads running smoothly." },
];

const registerBenefits = [
  { icon: Globe2, title: "Global & regional scheduling", text: "Distribute jobs across regions and clusters with location-aware policies." },
  { icon: LineChart, title: "Live monitoring & visibility", text: "Track jobs, workers, and clusters in real time with detailed history." },
  { icon: BrainCircuit, title: "Adaptive optimization", text: "ML-ready placement can adapt to load, failures, and runtime performance." },
];

export function AuthPage({ mode }: { mode: "signin" | "register" }) {
  const registering = mode === "register";
  return (
    <div className={`public-page auth-page ${registering ? "register-page" : "signin-page"}`}>
      <header className="auth-topbar"><Brand /></header>
      <main className="auth-layout public-container">
        <Reveal className="auth-story">
          <span className="public-eyebrow">Modern job orchestration</span>
          <h1>{registering ? <>Create your<br />PulseGrid account</> : <>Welcome back<br />to PulseGrid</>}</h1>
          <p>{registering ? "Join teams exploring distributed jobs with clarity, control, and confidence." : "The intelligent platform for distributed job scheduling and workload orchestration."}</p>
          <div className={registering ? "auth-benefit-cards" : "auth-benefit-list"}>
            {(registering ? registerBenefits : authBenefits).map((benefit) => {
              const Icon = benefit.icon;
              return <div className="auth-benefit" key={benefit.title}><span><Icon size={24} /></span><div><h3>{benefit.title}</h3><p>{benefit.text}</p></div></div>;
            })}
          </div>
          {registering
            ? <div className="security-note"><ShieldCheck size={25} /><span>Your data is secured with modern encryption and role-based access.</span></div>
            : null}
        </Reveal>
        <Reveal className="auth-card" delay={100}>
          {registering ? <RegistrationForm /> : <SignInForm />}
        </Reveal>
      </main>
      <AuthFooter registering={registering} />
    </div>
  );
}

function AuthCardBrand() {
  return <div className="auth-card-brand"><Brand compact /></div>;
}

function Field({ label, icon, type = "text", placeholder, hint, autoComplete }: { label: string; icon: ReactNode; type?: string; placeholder: string; hint?: string; autoComplete?: string }) {
  const [visible, setVisible] = useState(false);
  const password = type === "password";
  return (
    <label className="auth-field">
      <span>{label}</span>
      <div>{icon}<input type={password && visible ? "text" : type} placeholder={placeholder} autoComplete={autoComplete} />{password && <button type="button" aria-label={visible ? "Hide password" : "Show password"} onClick={() => setVisible(!visible)}>{visible ? <EyeOff size={18} /> : <Eye size={18} />}</button>}</div>
      {hint && <small>{hint}</small>}
    </label>
  );
}

function SignInForm() {
  const submit = (event: FormEvent) => { event.preventDefault(); window.location.hash = "/jobs"; };
  return (
    <form onSubmit={submit}>
      <AuthCardBrand />
      <div className="auth-card-heading"><h2>Sign in to your account</h2><p>Enter your credentials to access your workspace.</p></div>
      <Field label="Email address" icon={<Mail size={18} />} type="email" placeholder="you@example.com" autoComplete="email" />
      <Field label="Password" icon={<LockKeyhole size={18} />} type="password" placeholder="Enter your password" autoComplete="current-password" />
      <div className="auth-options"><label><input type="checkbox" />Remember me</label><button type="button">Forgot password?</button></div>
      <button className="public-primary auth-submit" type="submit">Sign in</button>
      <SocialDivider text="or" />
      <div className="social-stack"><SocialButton provider="google" /><SocialButton provider="github" /></div>
      <p className="auth-switch">Don&apos;t have an account? <button type="button" onClick={() => goPublic("register")}>Create an account</button></p>
    </form>
  );
}

function RegistrationForm() {
  const submit = (event: FormEvent) => { event.preventDefault(); window.location.hash = "/jobs"; };
  return (
    <form onSubmit={submit}>
      <div className="auth-card-heading align-left"><h2>Create your account</h2><p>Fill in the details below to get started.</p></div>
      <Field label="Full name" icon={<User size={18} />} placeholder="Enter your full name" autoComplete="name" />
      <Field label="Email" icon={<Mail size={18} />} type="email" placeholder="you@example.com" autoComplete="email" />
      <Field label="Password" icon={<LockKeyhole size={18} />} type="password" placeholder="Create a strong password" hint="At least 8 characters with a mix of letters, numbers, and symbols." autoComplete="new-password" />
      <Field label="Confirm password" icon={<LockKeyhole size={18} />} type="password" placeholder="Confirm your password" autoComplete="new-password" />
      <button className="public-primary auth-submit" type="submit">Create account</button>
      <SocialDivider text="or continue with" />
      <div className="social-grid"><SocialButton provider="google" /><SocialButton provider="github" /></div>
      <p className="auth-switch">Already have an account? <button type="button" onClick={() => goPublic("signin")}>Sign in</button></p>
    </form>
  );
}

function SocialDivider({ text }: { text: string }) {
  return <div className="social-divider"><i /><span>{text}</span><i /></div>;
}

function SocialButton({ provider }: { provider: "google" | "github" }) {
  return (
    <button className="social-button" type="button">
      {provider === "github" ? <FaGithub size={21} color="#181717" /> : <FcGoogle size={21} />}
      Continue with {provider === "github" ? "GitHub" : "Google"}
    </button>
  );
}

function AuthFooter({ registering }: { registering: boolean }) {
  return (
    <footer className="auth-footer">
      <div className="public-container">
        {registering && <Brand compact />}
        {registering ? <nav><button>Product</button><button>Features</button><button>Pricing</button><button>Docs</button><button>Company</button></nav> : <span />}
        <small>© 2026 PulseGrid. All rights reserved.</small>
        {!registering && <nav><button>Privacy Policy</button><i /><button>Terms of Service</button></nav>}
      </div>
    </footer>
  );
}
