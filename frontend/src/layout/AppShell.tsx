import {
  useEffect,
  useRef,
  useState,
  type KeyboardEvent as ReactKeyboardEvent,
} from "react";
import { NavLink, Outlet, useNavigate } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import {
  ArrowRight,
  BarChart3,
  Bell,
  ChevronDown,
  ChevronRight,
  CirclePlus,
  Database,
  History,
  Network,
  Search,
  Server,
  Settings,
} from "lucide-react";
import { useAuth } from "../auth/AuthProvider";
import { operationsApi, type SearchItem } from "../api/operations";
import { useRealtime } from "../hooks/useRealtime";
import { notificationsApi } from "../api/notifications";
import { formatDateTime } from "../lib/format";

export function AppShell() {
  const { user, logout } = useAuth();
  const nav = useNavigate();
  const realtime = useRealtime(user);
  const [searchOpen, setSearchOpen] = useState(false);
  const [activityOpen, setActivityOpen] = useState(false);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [term, setTerm] = useState("");
  const [debouncedTerm, setDebouncedTerm] = useState("");
  const [selected, setSelected] = useState(0);
  const searchTrigger = useRef<HTMLButtonElement>(null);
  const palette = useRef<HTMLDivElement>(null);
  const activityTrigger = useRef<HTMLButtonElement>(null);
  const activityPanel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    document.documentElement.dataset.theme = "light";
    document.documentElement.dataset.themePreference = "light";
    localStorage.setItem("pulsegrid-theme", "light");
  }, []);
  useEffect(() => {
    const timeout = window.setTimeout(() => setDebouncedTerm(term.trim()), 250);
    return () => window.clearTimeout(timeout);
  }, [term]);

  const search = useQuery({
    queryKey: ["search", debouncedTerm],
    queryFn: ({ signal }) => operationsApi.search(debouncedTerm, signal),
    enabled: debouncedTerm.length >= 2,
  });
  const activity = useQuery({
    queryKey: ["activity"],
    queryFn: operationsApi.activity,
    enabled: activityOpen,
  });
  const summary = useQuery({
    queryKey: ["dashboard-summary"],
    queryFn: operationsApi.summary,
    staleTime: 15_000,
  });
  const notifications = useQuery({
    queryKey: ["notifications"],
    queryFn: () => notificationsApi.list("all"),
    refetchInterval: 15_000,
  });
  const results = search.data
    ? [...search.data.jobs, ...search.data.clusters, ...search.data.workers]
    : [];
  const navigation = [
    { name: "Jobs", path: "/jobs", icon: Database },
    { name: "Create Job", path: "/create", icon: CirclePlus },
    { name: "Clusters", path: "/clusters", icon: Server },
    { name: "Workers", path: "/workers", icon: Network },
    { name: "History", path: "/history", icon: History },
    { name: "Settings", path: "/settings", icon: Settings },
    { name: "Metrics", path: "/metrics", icon: BarChart3 },
  ];

  function openSearch() {
    setActivityOpen(false);
    setNotificationsOpen(false);
    setSelected(0);
    setSearchOpen(true);
  }
  function closeSearch() {
    setSearchOpen(false);
    window.setTimeout(() => searchTrigger.current?.focus());
  }
  function closeActivity(restoreFocus = true) {
    setActivityOpen(false);
    if (restoreFocus) window.setTimeout(() => activityTrigger.current?.focus());
  }
  function toggleActivity() {
    if (activityOpen) closeActivity();
    else {
      setSearchOpen(false);
      setNotificationsOpen(false);
      setActivityOpen(true);
    }
  }
  function openResult(result: SearchItem) {
    nav(`/${result.kind === "job" ? "jobs" : `${result.kind}s`}/${result.id}`);
    closeSearch();
  }
  function trapFocus(event: ReactKeyboardEvent, container: HTMLElement | null) {
    if (event.key !== "Tab" || !container) return;
    const focusable = [
      ...container.querySelectorAll<HTMLElement>(
        "a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex='-1'])",
      ),
    ];
    if (!focusable.length) return;
    const first = focusable[0],
      last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }
  function handlePaletteKeys(event: ReactKeyboardEvent) {
    if (event.key === "ArrowDown" && results.length) {
      event.preventDefault();
      setSelected((value) => (value + 1) % results.length);
    } else if (event.key === "ArrowUp" && results.length) {
      event.preventDefault();
      setSelected((value) => (value - 1 + results.length) % results.length);
    } else if (event.key === "Enter" && results[selected]) {
      event.preventDefault();
      openResult(results[selected]);
    } else trapFocus(event, palette.current);
  }

  useEffect(() => {
    const key = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        openSearch();
      }
      if (event.key === "Escape") {
        if (searchOpen) closeSearch();
        else if (activityOpen) closeActivity();
        else if (notificationsOpen) setNotificationsOpen(false);
      }
    };
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  }, [searchOpen, activityOpen, notificationsOpen]);
  useEffect(() => {
    if (!activityOpen) return;
    const frame = window.requestAnimationFrame(() =>
      activityPanel.current
        ?.querySelector<HTMLElement>("button:not([disabled]), a[href]")
        ?.focus(),
    );
    const outside = (event: PointerEvent) => {
      const target = event.target as Node;
      if (
        !activityPanel.current?.contains(target) &&
        !activityTrigger.current?.contains(target)
      )
        closeActivity(false);
    };
    document.addEventListener("pointerdown", outside);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener("pointerdown", outside);
    };
  }, [activityOpen]);

  return (
    <div className="shell">
      <aside>
        <NavLink className="brand" to="/jobs">
          <span className="brand-grid" aria-hidden="true">
            {Array.from({ length: 9 }, (_, index) => (
              <i key={index} />
            ))}
          </span>
          <span>PulseGrid</span>
        </NavLink>
        <nav className="shell-nav" aria-label="Dashboard navigation">
          {navigation.map(({ name, path, icon: Icon }) => (
            <NavLink key={path} to={path} aria-label={name}>
              <Icon size={20} strokeWidth={1.7} />
              <span>{name}</span>
            </NavLink>
          ))}
        </nav>
        <section className="sidebar-health" aria-label="System health">
          <span>
            <i aria-hidden="true" />
            System healthy
          </span>
          <ChevronRight size={15} />
          <small>All systems operating normally</small>
        </section>
        <section
          className="sidebar-summary"
          aria-label="Live dashboard summary"
        >
          <div>
            <b>Quick stats</b>
          </div>
          <dl>
            <div>
              <dt>
                <Server size={15} />
                Clusters
              </dt>
              <dd>{summary.data ? summary.data.totalClusters : "—"}</dd>
            </div>
            <div>
              <dt>
                <Network size={15} />
                Workers
              </dt>
              <dd>{summary.data ? summary.data.totalWorkers : "—"}</dd>
            </div>
            <div>
              <dt>
                <Database size={15} />
                Jobs
              </dt>
              <dd>{summary.data ? summary.data.totalJobs : "—"}</dd>
            </div>
          </dl>
          <NavLink to="/metrics">
            View metrics <ArrowRight size={15} />
          </NavLink>
        </section>
      </aside>
      <section className="shell-main">
        <header>
          <button
            ref={searchTrigger}
            className="search-trigger"
            aria-label="Search jobs and topology"
            onClick={openSearch}
          >
            <Search size={18} />
            <span>Search jobs, clusters, workers…</span>
            <kbd>⌘ K</kbd>
          </button>
          <button
            ref={activityTrigger}
            className="health-pill"
            aria-label="Activity"
            aria-expanded={activityOpen}
            aria-haspopup="dialog"
            aria-controls="activity-panel"
            onClick={toggleActivity}
          >
            <i aria-hidden="true" />
            System healthy
          </button>
          <span className={`connection-state ${realtime}`} role="status">
            <i aria-hidden="true" />
            WebSocket{" "}
            {realtime === "connected"
              ? "connected"
              : realtime === "disconnected"
                ? "reconnecting"
                : "starting"}
          </span>
          <button
            className="notification-icon notification-trigger"
            aria-label={`Notifications${notifications.data?.unreadCount ? `, ${notifications.data.unreadCount} unread` : ""}`}
            aria-expanded={notificationsOpen}
            aria-haspopup="dialog"
            aria-controls="notifications-panel"
            onClick={() => {
              setSearchOpen(false);
              setActivityOpen(false);
              setNotificationsOpen((open) => !open);
            }}
          >
            <Bell size={20} />
            {!!notifications.data?.unreadCount && (
              <b>{notifications.data.unreadCount}</b>
            )}
          </button>
          <span className="user-chip">
            <i>{user?.displayName?.slice(0, 2).toUpperCase() || "PG"}</i>
            <span>
              <b>{user?.displayName}</b>
              <small>{user?.email}</small>
            </span>
          </span>
          <button
            className="icon-action"
            aria-label="Sign out"
            title="Sign out"
            onClick={() => {
              void logout().catch(() => undefined);
            }}
          >
            <ChevronDown size={17} />
          </button>
        </header>
        {searchOpen && (
          <div
            className="overlay"
            role="dialog"
            aria-modal="true"
            aria-label="Global search"
            onKeyDown={handlePaletteKeys}
            onPointerDown={(event) => {
              if (event.target === event.currentTarget) closeSearch();
            }}
          >
            <div className="palette" ref={palette}>
              <label>
                Search
                <input
                  autoFocus
                  value={term}
                  onChange={(event) => {
                    setTerm(event.target.value);
                    setSelected(0);
                  }}
                  placeholder="Type at least two characters"
                  aria-controls="global-search-results"
                />
              </label>
              <div
                id="global-search-results"
                role="listbox"
                aria-label="Search results"
              >
                {results.map((result, index) => (
                  <button
                    role="option"
                    aria-selected={index === selected}
                    key={result.kind + result.id}
                    onMouseEnter={() => setSelected(index)}
                    onClick={() => openResult(result)}
                  >
                    {result.label}
                    <small>{result.kind}</small>
                  </button>
                ))}
              </div>
              {debouncedTerm.length >= 2 &&
                !search.isFetching &&
                results.length === 0 && <p>No matching jobs or topology.</p>}
              <button onClick={closeSearch}>Close</button>
            </div>
          </div>
        )}
        {notificationsOpen && (
          <div
            id="notifications-panel"
            className="activity-panel notification-panel"
            role="dialog"
            aria-modal="true"
            aria-labelledby="notifications-heading"
          >
            <div className="activity-heading">
              <h2 id="notifications-heading">Notifications</h2>
              <div>
                {!!notifications.data?.unreadCount && (
                  <button
                    type="button"
                    onClick={async () => {
                      await notificationsApi.readAll();
                      await notifications.refetch();
                    }}
                  >
                    Read all
                  </button>
                )}
                <button
                  type="button"
                  aria-label="Close notifications"
                  onClick={() => setNotificationsOpen(false)}
                >
                  &times;
                </button>
              </div>
            </div>
            {notifications.data?.items.length ? (
              notifications.data.items.map((item) => (
                <button
                  className={item.readAt ? "" : "unread"}
                  key={item.id}
                  onClick={async () => {
                    if (!item.readAt) await notificationsApi.read(item.id);
                    setNotificationsOpen(false);
                    await notifications.refetch();
                    if (item.jobId) nav(`/jobs/${item.jobId}`);
                  }}
                >
                  <b>{item.title}</b>
                  <span>{item.message}</span>
                  <time>{formatDateTime(item.createdAt)}</time>
                </button>
              ))
            ) : (
              <p>No dashboard notifications.</p>
            )}
          </div>
        )}
        {activityOpen && (
          <div
            id="activity-panel"
            ref={activityPanel}
            className="activity-panel"
            role="dialog"
            aria-modal="true"
            aria-labelledby="activity-heading"
            onKeyDown={(event) => trapFocus(event, activityPanel.current)}
          >
            <div className="activity-heading">
              <h2 id="activity-heading">Recent activity</h2>
              <button
                type="button"
                aria-label="Close activity"
                onClick={() => closeActivity()}
              >
                &times;
              </button>
            </div>
            {activity.data?.length ? (
              activity.data.map((item) => (
                <button
                  key={item.eventId}
                  onClick={() => {
                    nav(`/jobs/${item.jobId}`);
                    closeActivity(false);
                  }}
                >
                  <b>{item.jobName}</b>
                  <span>{item.eventType}</span>
                </button>
              ))
            ) : (
              <p>No recent job activity.</p>
            )}
          </div>
        )}
        <Outlet />
      </section>
    </div>
  );
}
