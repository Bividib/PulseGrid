import { useEffect, useRef, useState, type KeyboardEvent as ReactKeyboardEvent } from "react";
import { NavLink, Outlet, useNavigate } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { Activity, BriefcaseBusiness, Cpu, History, LogOut, Plus, Search, Server, Settings } from "lucide-react";
import { useAuth } from "../auth/AuthProvider";
import { operationsApi, type SearchItem } from "../api/operations";
import { useRealtime } from "../hooks/useRealtime";

export function AppShell() {
  const { user, logout } = useAuth();
  const nav = useNavigate();
  const realtime = useRealtime(user);
  const [searchOpen, setSearchOpen] = useState(false);
  const [activityOpen, setActivityOpen] = useState(false);
  const [term, setTerm] = useState("");
  const [debouncedTerm, setDebouncedTerm] = useState("");
  const [selected, setSelected] = useState(0);
  const searchTrigger = useRef<HTMLButtonElement>(null);
  const palette = useRef<HTMLDivElement>(null);
  const activityTrigger = useRef<HTMLButtonElement>(null);
  const activityPanel = useRef<HTMLDivElement>(null);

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
  const results = search.data
    ? [...search.data.jobs, ...search.data.clusters, ...search.data.workers]
    : [];
  const navigation = [
    { name: "Jobs", path: "/jobs", icon: BriefcaseBusiness },
    { name: "Create Job", path: "/create", icon: Plus },
    { name: "Clusters", path: "/clusters", icon: Server },
    { name: "Workers", path: "/workers", icon: Cpu },
    { name: "History", path: "/history", icon: History },
    { name: "Settings", path: "/settings", icon: Settings },
  ];

  function openSearch() {
    setActivityOpen(false);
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
      setActivityOpen(true);
    }
  }
  function openResult(result: SearchItem) {
    nav(`/${result.kind === "job" ? "jobs" : `${result.kind}s`}/${result.id}`);
    closeSearch();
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
      }
    };
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  }, [searchOpen, activityOpen]);

  useEffect(() => {
    if (!activityOpen) return;
    const frame = window.requestAnimationFrame(() => {
      activityPanel.current?.querySelector<HTMLElement>("button:not([disabled]), a[href]")?.focus();
    });
    const closeOnOutsidePointer = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!activityPanel.current?.contains(target) && !activityTrigger.current?.contains(target)) {
        closeActivity(false);
      }
    };
    document.addEventListener("pointerdown", closeOnOutsidePointer);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener("pointerdown", closeOnOutsidePointer);
    };
  }, [activityOpen]);

  function trapFocus(event: ReactKeyboardEvent, container: HTMLElement | null) {
    if (event.key !== "Tab" || !container) return;
    const focusable = [...container.querySelectorAll<HTMLElement>(
      "a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex='-1'])"
    )];
    if (!focusable.length) return;
    const first = focusable[0], last = focusable[focusable.length - 1];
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

  return (
    <div className="shell">
      <aside>
        <NavLink className="brand" to="/jobs">
          <span className="brand-grid" aria-hidden="true">{Array.from({ length: 9 }, (_, index) => <i key={index} />)}</span>
          <span>PulseGrid</span>
        </NavLink>
        <nav className="shell-nav" aria-label="Dashboard navigation">
          {navigation.map(({ name, path, icon: Icon }) => <NavLink key={path} to={path} aria-label={name}><Icon size={19} /><span>{name}</span></NavLink>)}
        </nav>
        <div className="sidebar-note"><span>PG</span><div><b>Local project</b><small>Trusted workloads only</small></div></div>
      </aside>
      <section className="shell-main">
        <header>
          <button ref={searchTrigger} className="search-trigger" aria-label="Search jobs and topology" onClick={openSearch}><Search size={18} /><span>Search jobs and topology</span><kbd>Ctrl K</kbd></button>
          <button ref={activityTrigger} className="topbar-button" aria-label="Activity" aria-expanded={activityOpen} aria-haspopup="dialog" aria-controls="activity-panel" onClick={toggleActivity}><Activity size={18} /><span>Activity</span></button>
          <span className="user-chip"><i>{user?.displayName?.slice(0, 2).toUpperCase() || "PG"}</i><span><b>{user?.displayName}</b><small>{user?.email}</small></span></span>
          <button className="icon-action" aria-label="Sign out" title="Sign out" onClick={() => { void logout().catch(() => undefined); }}><LogOut size={18} /></button>
        </header>
        {realtime === "disconnected" && <div className="realtime-banner" role="status">Live updates are reconnecting. API snapshots remain authoritative.</div>}
        {searchOpen && (
          <div className="overlay" role="dialog" aria-modal="true" aria-label="Global search" onKeyDown={handlePaletteKeys} onPointerDown={(event) => { if (event.target === event.currentTarget) closeSearch(); }}>
            <div className="palette" ref={palette}>
              <label>Search<input autoFocus value={term} onChange={(event) => { setTerm(event.target.value); setSelected(0); }} placeholder="Type at least two characters" aria-controls="global-search-results" /></label>
              <div id="global-search-results" role="listbox" aria-label="Search results">
                {results.map((result, index) => <button role="option" aria-selected={index === selected} key={result.kind + result.id} onMouseEnter={() => setSelected(index)} onClick={() => openResult(result)}>{result.label}<small>{result.kind}</small></button>)}
              </div>
              {debouncedTerm.length >= 2 && !search.isFetching && results.length === 0 && <p>No matching jobs or topology.</p>}
              <button onClick={closeSearch}>Close</button>
            </div>
          </div>
        )}
        {activityOpen && <div id="activity-panel" ref={activityPanel} className="activity-panel" role="dialog" aria-modal="true" aria-labelledby="activity-heading" onKeyDown={(event) => trapFocus(event, activityPanel.current)}><div className="activity-heading"><h2 id="activity-heading">Recent activity</h2><button type="button" aria-label="Close activity" onClick={() => closeActivity()}>&times;</button></div>{activity.data?.length ? activity.data.map((item) => <button key={item.eventId} onClick={() => { nav(`/jobs/${item.jobId}`); closeActivity(false); }}><b>{item.jobName}</b><span>{item.eventType}</span></button>) : <p>No recent job activity.</p>}</div>}
        <Outlet />
      </section>
    </div>
  );
}
