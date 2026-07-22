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
  CheckCheck,
  CirclePlus,
  Database,
  History,
  LogOut,
  Network,
  Search,
  Server,
  Settings,
  Trash2,
  X,
} from "lucide-react";
import { useAuth } from "../auth/AuthProvider";
import { operationsApi, type SearchItem } from "../api/operations";
import { useRealtime } from "../hooks/useRealtime";
import { notificationsApi } from "../api/notifications";
import { settingsApi } from "../api/settings";
import { formatDateTime } from "../lib/format";
import { qk } from "../lib/queryKeys";

export function AppShell() {
  const { user, logout } = useAuth();
  const nav = useNavigate();
  useRealtime(user);
  const [searchOpen, setSearchOpen] = useState(false);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [notificationBusy, setNotificationBusy] = useState<string | null>(null);
  const [notificationError, setNotificationError] = useState("");
  const [term, setTerm] = useState("");
  const [debouncedTerm, setDebouncedTerm] = useState("");
  const [selected, setSelected] = useState(0);
  const searchTrigger = useRef<HTMLButtonElement>(null);
  const palette = useRef<HTMLDivElement>(null);
  const notificationTrigger = useRef<HTMLButtonElement>(null);
  const notificationPanel = useRef<HTMLDivElement>(null);

  const userSettings = useQuery({
    queryKey: qk.settings,
    queryFn: settingsApi.get,
    enabled: Boolean(user),
  });
  useEffect(() => {
    const preference = userSettings.data?.theme ?? localStorage.getItem("pulsegrid-theme") ?? "system";
    const media = window.matchMedia("(prefers-color-scheme: dark)");
    const apply = () => {
      const resolved = preference === "system" ? (media.matches ? "dark" : "light") : preference;
      document.documentElement.dataset.theme = resolved;
      document.documentElement.dataset.themePreference = preference;
      localStorage.setItem("pulsegrid-theme", preference);
    };
    apply();
    if (preference !== "system") return;
    media.addEventListener("change", apply);
    return () => media.removeEventListener("change", apply);
  }, [userSettings.data?.theme]);
  useEffect(() => {
    const timeout = window.setTimeout(() => setDebouncedTerm(term.trim()), 250);
    return () => window.clearTimeout(timeout);
  }, [term]);

  const search = useQuery({
    queryKey: ["search", debouncedTerm],
    queryFn: ({ signal }) => operationsApi.search(debouncedTerm, signal),
    enabled: debouncedTerm.length >= 2,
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
    setNotificationsOpen(false);
    setSelected(0);
    setSearchOpen(true);
  }
  function closeSearch() {
    setSearchOpen(false);
    window.setTimeout(() => searchTrigger.current?.focus());
  }
  function closeNotifications(restoreFocus = true) {
    setNotificationsOpen(false);
    setNotificationError("");
    if (restoreFocus)
      window.setTimeout(() => notificationTrigger.current?.focus());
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
        else if (notificationsOpen) closeNotifications();
      }
    };
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  }, [searchOpen, notificationsOpen]);
  useEffect(() => {
    if (!notificationsOpen) return;
    const frame = window.requestAnimationFrame(() =>
      notificationPanel.current
        ?.querySelector<HTMLElement>("button:not([disabled]), a[href]")
        ?.focus(),
    );
    const outside = (event: PointerEvent) => {
      const target = event.target as Node;
      if (
        !notificationPanel.current?.contains(target) &&
        !notificationTrigger.current?.contains(target)
      )
        closeNotifications(false);
    };
    document.addEventListener("pointerdown", outside);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener("pointerdown", outside);
    };
  }, [notificationsOpen]);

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
            ref={notificationTrigger}
            className="notification-icon notification-trigger"
            aria-label={`Notifications${notifications.data?.unreadCount ? `, ${notifications.data.unreadCount} unread` : ""}`}
            aria-expanded={notificationsOpen}
            aria-haspopup="dialog"
            aria-controls="notifications-panel"
            onClick={() => {
              setSearchOpen(false);
              setNotificationsOpen((open) => !open);
              setNotificationError("");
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
            <LogOut size={18} />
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
            ref={notificationPanel}
            className="activity-panel notification-panel"
            role="dialog"
            aria-modal="true"
            aria-labelledby="notifications-heading"
            onKeyDown={(event) =>
              trapFocus(event, notificationPanel.current)
            }
          >
            <div className="activity-heading">
              <div className="notification-title">
                <h2 id="notifications-heading">Notifications</h2>
                {!!notifications.data?.totalItems && (
                  <span>{notifications.data.totalItems}</span>
                )}
              </div>
              <div className="notification-toolbar">
                {!!notifications.data?.unreadCount && (
                  <button
                    type="button"
                    className="notification-action primary"
                    disabled={notificationBusy !== null}
                    onClick={async () => {
                      setNotificationBusy("read-all");
                      setNotificationError("");
                      try {
                        await notificationsApi.readAll();
                        await notifications.refetch();
                      } catch {
                        setNotificationError(
                          "Notifications could not be marked as read.",
                        );
                      } finally {
                        setNotificationBusy(null);
                      }
                    }}
                  >
                    <CheckCheck size={15} />
                    Mark all read
                  </button>
                )}
                {!!notifications.data?.items.length && (
                  <button
                    type="button"
                    className="notification-action secondary"
                    disabled={notificationBusy !== null}
                    onClick={async () => {
                      if (
                        !window.confirm(
                          "Delete all notifications? This cannot be undone.",
                        )
                      )
                        return;
                      setNotificationBusy("delete-all");
                      setNotificationError("");
                      try {
                        await notificationsApi.deleteAll();
                        await notifications.refetch();
                      } catch {
                        setNotificationError(
                          "Notifications could not be deleted.",
                        );
                      } finally {
                        setNotificationBusy(null);
                      }
                    }}
                  >
                    <Trash2 size={15} />
                    Delete all
                  </button>
                )}
                <button
                  type="button"
                  className="notification-close"
                  aria-label="Close notifications"
                  onClick={() => closeNotifications()}
                >
                  <X size={18} />
                </button>
              </div>
            </div>
            {notificationError && (
              <p className="notification-error" role="alert">
                {notificationError}
              </p>
            )}
            {notifications.data?.items.length ? (
              <div className="notification-list">
                {notifications.data.items.map((item) => (
                  <article
                    className={`notification-card${item.readAt ? "" : " unread"}`}
                    key={item.id}
                  >
                    <button
                      type="button"
                      className="notification-content"
                      onClick={async () => {
                        if (!item.readAt) await notificationsApi.read(item.id);
                        closeNotifications(false);
                        await notifications.refetch();
                        if (item.jobId) nav(`/jobs/${item.jobId}`);
                      }}
                    >
                      <span className="notification-copy">
                        <b>{item.title}</b>
                        <span>{item.message}</span>
                      </span>
                      <time>{formatDateTime(item.createdAt)}</time>
                    </button>
                    <button
                      type="button"
                      className="notification-delete"
                      aria-label={`Delete notification: ${item.title}`}
                      title="Delete notification"
                      disabled={notificationBusy !== null}
                      onClick={async () => {
                        setNotificationBusy(item.id);
                        setNotificationError("");
                        try {
                          await notificationsApi.delete(item.id);
                          await notifications.refetch();
                        } catch {
                          setNotificationError(
                            "The notification could not be deleted.",
                          );
                        } finally {
                          setNotificationBusy(null);
                        }
                      }}
                    >
                      <Trash2 size={16} />
                    </button>
                  </article>
                ))}
              </div>
            ) : (
              <p className="notification-empty">No notifications.</p>
            )}
          </div>
        )}
        <Outlet />
      </section>
    </div>
  );
}
