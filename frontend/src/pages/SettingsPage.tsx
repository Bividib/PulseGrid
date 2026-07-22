import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Activity, Bell, BriefcaseBusiness, Check, Moon, RefreshCw, Save, Sun, UserRound } from "lucide-react";
import { operationsApi } from "../api/operations";
import { notificationsApi, type NotificationPreferences } from "../api/notifications";
import { settingsApi } from "../api/settings";
import { topologyApi } from "../api/topology";
import { useAuth } from "../auth/AuthProvider";
import type { Settings } from "../api/contracts";
import { useRealtime } from "../hooks/useRealtime";
import { qk } from "../lib/queryKeys";
import { ErrorState, Loading } from "./States";
import { RuntimePolicyPanel } from "../components/topology/RuntimePolicyPanel";
import { formatTime } from "../lib/format";

function SettingsCard({ icon, title, description, children, className = "" }: {
  icon: ReactNode;
  title: string;
  description: string;
  children: ReactNode;
  className?: string;
}) {
  return <section className={`settings-card ${className}`}>
    <header><span className="settings-card-icon">{icon}</span><div><h2>{title}</h2><p>{description}</p></div></header>
    {children}
  </section>;
}

function CardFeedback({ pending, success, error }: { pending: boolean; success: boolean; error: boolean }) {
  if (pending) return <span className="settings-feedback">Saving…</span>;
  if (error) return <span className="settings-feedback error">Could not save changes.</span>;
  if (success) return <span className="settings-feedback success"><Check size={13} /> Saved</span>;
  return null;
}

export function SettingsPage() {
  const { user, refresh } = useAuth();
  const realtime = useRealtime(user);
  const queryClient = useQueryClient();
  const query = useQuery({ queryKey: qk.settings, queryFn: settingsApi.get });
  const clusters = useQuery({ queryKey: qk.clusters, queryFn: topologyApi.clusters });
  const summary = useQuery({ queryKey: ["dashboard-summary"], queryFn: operationsApi.summary });
  const preferenceQuery = useQuery({ queryKey: ["notification-preferences"], queryFn: notificationsApi.preferences });
  const [settings, setSettings] = useState<Settings | null>(null);
  const [name, setName] = useState(user?.displayName ?? "");
  const [preferences, setPreferences] = useState<NotificationPreferences | null>(null);
  useEffect(() => { if (query.data) setSettings({ ...query.data, theme: query.data.theme === "dark" ? "dark" : "light" }); }, [query.data]);
  useEffect(() => { setName(user?.displayName ?? ""); }, [user?.displayName]);
  useEffect(() => { if (preferenceQuery.data) setPreferences(preferenceQuery.data); }, [preferenceQuery.data]);

  const profileSave = useMutation({ mutationFn: () => settingsApi.profile(name.trim(), null), onSuccess: async () => { await refresh(); } });
  const defaultsSave = useMutation({
    mutationFn: () => settingsApi.save({
      ...(query.data ?? settings!),
      defaultRegionMode: settings!.defaultRegionMode,
      defaultPreferredRegion: settings!.defaultPreferredRegion,
      defaultTimeoutSeconds: settings!.defaultTimeoutSeconds,
      defaultMaxRetries: settings!.defaultMaxRetries,
    }),
    onSuccess: value => { setSettings(value); queryClient.setQueryData(qk.settings, value); },
  });
  const appearanceSave = useMutation({
    mutationFn: () => settingsApi.save({ ...(query.data ?? settings!), theme: settings!.theme }),
    onSuccess: value => { setSettings(value); queryClient.setQueryData(qk.settings, value); },
  });
  const preferencesSave = useMutation({ mutationFn: () => notificationsApi.savePreferences(preferences!), onSuccess: setPreferences });

  if (query.isError) return <ErrorState retry={() => query.refetch()} />;
  if (query.isLoading || !settings) return <Loading />;
  const submit = (event: FormEvent, action: () => void) => { event.preventDefault(); action(); };
  return <main className="page settings-page settings-redesign">
    <header className="page-title"><div><h1>Settings</h1><p>Manage your account, defaults, preferences, and system behavior.</p></div></header>
    <div className="settings-card-grid">
      <SettingsCard className="profile-settings-card" icon={<UserRound size={20} />} title="Profile" description="Your authenticated identity for owner-scoped job records.">
        <form onSubmit={event => submit(event, () => profileSave.mutate())}>
          <div className="settings-form-grid">
            <label>Display name<input required minLength={2} value={name} onChange={event => setName(event.target.value)} /></label>
            <label>Email<input disabled value={user?.email ?? ""} /></label>
          </div>
          <footer><CardFeedback pending={profileSave.isPending} success={profileSave.isSuccess} error={profileSave.isError} /><button className="primary"><Save size={15} /> Save changes</button></footer>
        </form>
      </SettingsCard>

      <SettingsCard className="job-defaults-card" icon={<BriefcaseBusiness size={20} />} title="Job defaults" description="Applied to new jobs before any restored draft or clone values.">
        <form onSubmit={event => submit(event, () => defaultsSave.mutate())}>
          <div className="settings-form-grid">
            <label>Region mode<select value={settings.defaultRegionMode} onChange={event => setSettings({ ...settings, defaultRegionMode: event.target.value })}><option>ANY</option><option>PREFER</option><option>REQUIRE</option></select></label>
            <label>Preferred region<select required={settings.defaultRegionMode === "REQUIRE"} disabled={settings.defaultRegionMode === "ANY"} value={settings.defaultPreferredRegion ?? ""} onChange={event => setSettings({ ...settings, defaultPreferredRegion: event.target.value || null })}><option value="">None</option>{clusters.data?.map(cluster => <option key={cluster.region} value={cluster.region}>{cluster.name} ({cluster.region})</option>)}</select></label>
            <label>Timeout (seconds)<input type="number" min="1" max="86400" required value={settings.defaultTimeoutSeconds} onChange={event => setSettings({ ...settings, defaultTimeoutSeconds: Number(event.target.value) })} /></label>
            <label>Maximum retries<input type="number" min="0" max="10" required value={settings.defaultMaxRetries} onChange={event => setSettings({ ...settings, defaultMaxRetries: Number(event.target.value) })} /></label>
          </div>
          <p className="settings-guidance"><b>ANY</b> selects any feasible region. <b>PREFER</b> may fall back. <b>REQUIRE</b> never falls back.</p>
          <footer><CardFeedback pending={defaultsSave.isPending} success={defaultsSave.isSuccess} error={defaultsSave.isError} /><button className="primary" disabled={defaultsSave.isPending || appearanceSave.isPending}><Save size={15} /> Save changes</button></footer>
        </form>
      </SettingsCard>

      <SettingsCard icon={<Sun size={20} />} title="Appearance" description="Choose how PulseGrid looks when you work.">
        <form onSubmit={event => submit(event, () => appearanceSave.mutate())}>
          <label className="settings-field-label">Theme</label>
          <div className="theme-picker" role="radiogroup" aria-label="Theme">
            <button type="button" role="radio" aria-checked={settings.theme === "light"} onClick={() => setSettings({ ...settings, theme: "light" })}><Sun size={17} /> Light</button>
            <button type="button" role="radio" aria-checked={settings.theme === "dark"} onClick={() => setSettings({ ...settings, theme: "dark" })}><Moon size={17} /> Dark</button>
          </div>
          <p className="settings-muted">Your preference is stored with your account.</p>
          <footer><CardFeedback pending={appearanceSave.isPending} success={appearanceSave.isSuccess} error={appearanceSave.isError} /><button className="primary" disabled={appearanceSave.isPending || defaultsSave.isPending}><Save size={15} /> Save changes</button></footer>
        </form>
      </SettingsCard>

      <SettingsCard icon={<Activity size={20} />} title="Diagnostics" description="Runtime health and system component status.">
        <button className="settings-refresh" type="button" disabled={summary.isFetching} onClick={() => summary.refetch()}><RefreshCw size={15} /> Refresh</button>
        <div className="settings-diagnostics">
          <article><i className={summary.isError ? "bad" : ""} /><div><b>Authenticated API</b><em>{summary.isError ? "Unavailable" : summary.isSuccess ? "Reachable" : "Checking"}</em><span>{summary.isSuccess ? `Snapshot generated ${formatTime(summary.data.generatedAt)}` : "Checking the bounded summary endpoint"}</span></div></article>
          <article><i className={realtime === "disconnected" ? "bad" : ""} /><div><b>Realtime socket</b><em>{realtime === "connected" ? "Connected" : realtime === "disconnected" ? "Disconnected" : "Connecting"}</em><span>Advisory live refresh</span></div></article>
        </div>
        <p className="settings-muted">REST snapshots remain authoritative if realtime updates are unavailable.</p>
      </SettingsCard>

      <RuntimePolicyPanel />

      {preferences && <SettingsCard icon={<Bell size={20} />} title="Notifications" description="These preferences affect the in-product UI only; no email or push delivery is implied.">
        <form onSubmit={event => submit(event, () => preferencesSave.mutate())}>
          <div className="settings-preferences">
            {([
              ["succeeded", "Succeeded jobs"], ["failed", "Failed, timed-out, or dead-lettered jobs"],
              ["retrying", "Retrying jobs"], ["cancelled", "Cancelled jobs"],
              ["administrativeOperations", "Administrative operations"],
            ] as const).map(([key, label]) => <label key={key}><input type="checkbox" checked={preferences[key]} onChange={event => setPreferences({ ...preferences, [key]: event.target.checked })} /><span>{label}</span></label>)}
          </div>
          <footer><CardFeedback pending={preferencesSave.isPending} success={preferencesSave.isSuccess} error={preferencesSave.isError} /><button className="primary"><Save size={15} /> Save preferences</button></footer>
        </form>
      </SettingsCard>}
    </div>
  </main>;
}
