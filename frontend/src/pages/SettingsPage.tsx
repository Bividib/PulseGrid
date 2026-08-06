import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { useMutation, useQuery, useQueryClient, type UseQueryResult } from "@tanstack/react-query";
import { Activity, Bell, BriefcaseBusiness, Check, ExternalLink, Moon, RefreshCw, Save, Sun, UserRound } from "lucide-react";
import { operationsApi, type BrokerStatus } from "../api/operations";
import { notificationsApi, type NotificationPreferences } from "../api/notifications";
import { settingsApi } from "../api/settings";
import { topologyApi } from "../api/topology";
import { useAuth } from "../auth/AuthProvider";
import type { Settings } from "../api/contracts";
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
  const queryClient = useQueryClient();
  const query = useQuery({ queryKey: qk.settings, queryFn: settingsApi.get });
  const clusters = useQuery({ queryKey: qk.clusters, queryFn: topologyApi.clusters });
  const brokerStatus = useQuery({ queryKey: ["broker-status"], queryFn: () => operationsApi.brokerStatus(), refetchInterval: 30_000, retry: false });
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
  const brokerRefresh = useMutation({
    mutationFn: () => operationsApi.brokerStatus(true),
    onSuccess: value => queryClient.setQueryData(["broker-status"], value),
  });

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

      <BrokerStatusCard query={brokerStatus} refreshing={brokerRefresh.isPending} onRefresh={() => brokerRefresh.mutate()} />

      <RuntimePolicyPanel />

      {preferences && <SettingsCard icon={<Bell size={20} />} title="Notifications" description="These preferences affect the in-product UI only; no email or push delivery is implied.">
        <form onSubmit={event => submit(event, () => preferencesSave.mutate())}>
          <div className="settings-preferences">
            {([
              ["succeeded", "Succeeded jobs"], ["failed", "Failed or timed-out jobs"],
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

function BrokerStatusCard({ query, refreshing, onRefresh }: {
  query: UseQueryResult<BrokerStatus, Error>;
  refreshing: boolean;
  onRefresh: () => void;
}) {
  const value = query.data;
  const unavailable = query.isError || value?.connection === "UNAVAILABLE";
  const attention = unavailable || value?.health === "ATTENTION_REQUIRED" || value?.health === "STALE";
  const healthLabel = query.isLoading ? "Checking" : unavailable ? "Unavailable" : value?.health === "HEALTHY" ? "Healthy" : value?.health === "STALE" ? "Stale" : "Attention required";
  const healthExplanation = brokerHealthExplanation(value, unavailable);
  const updatedAt = value?.lastSuccessfulAt ?? value?.generatedAt;
  return <section className="settings-card broker-status-card" aria-labelledby="broker-status-title">
    <header className="broker-card-header">
      <span className="settings-card-icon"><Activity size={20} /></span>
      <div className="broker-heading"><h2 id="broker-status-title">Broker status</h2><p>Solace PubSub+ messaging health for PulseGrid.</p></div>
      <div className="broker-header-actions">
        <span className={`broker-health ${attention ? "attention" : ""}`} title={healthExplanation} aria-label={`${healthLabel}. ${healthExplanation}`}>{healthLabel}</span>
        <button type="button" disabled={refreshing || query.isFetching} onClick={onRefresh}><RefreshCw className={refreshing ? "spin" : ""} size={14} /> Refresh</button>
        <small>{updatedAt ? `Updated ${formatTime(updatedAt)} · ${relativeAge(updatedAt)}` : "No successful snapshot"}</small>
      </div>
    </header>
    <div className="broker-status-list" aria-live="polite">
      <BrokerRow label="Broker connection" value={query.isLoading ? "Checking" : unavailable ? "Unavailable" : "Connected"} badge tone={unavailable ? "bad" : "good"} />
      <BrokerRow label="Message VPN" value={value ? `${value.messageVpn} · ${titleCase(value.vpnState)}` : "—"} />
      <BrokerRow label="Ingress rate" help="Messages received by the PulseGrid VPN." value={value ? `${value.ingressRate.toFixed(1)} msg/s` : "—"} />
      <BrokerRow label="Egress rate" help="Messages delivered to consumers." value={value ? `${value.egressRate.toFixed(1)} msg/s` : "—"} />
      <BrokerRow label="Queued messages" help="Across PulseGrid application queues. This value excludes the broker delivery-incident queue." value={value?.queuedMessages.toLocaleString("en-GB") ?? "—"} />
      <BrokerRow label="Delivery incidents" help="Messages awaiting investigation." value={value?.deliveryIncidents.toLocaleString("en-GB") ?? "—"} tone={value?.deliveryIncidents ? "bad" : "good"} />
      <BrokerRow label="Connected consumers" help="Expected PulseGrid consumers are connected." value={value ? `${value.connectedConsumers} / ${value.expectedConsumers}` : "—"} tone={value && value.connectedConsumers < value.expectedConsumers ? "bad" : undefined} />
      <BrokerRow label="Broker uptime" value={formatUptime(value?.uptimeSeconds)} />
    </div>
    <a className="broker-manager-link" href={value?.brokerManagerUrl ?? "http://localhost:8081"} target="_blank" rel="noreferrer"><ExternalLink size={13} /> Open Solace Broker Manager <span>→</span></a>
  </section>;
}

function BrokerRow({ label, help, value, badge = false, tone }: { label: string; help?: string; value: string; badge?: boolean; tone?: "good" | "bad" }) {
  return <div className="broker-status-row"><i className={tone === "bad" ? "bad" : ""} /><b>{label}</b>{help && <span>{help}</span>}<strong className={`${badge ? "broker-value-badge" : ""} ${tone ?? ""}`}>{value}</strong></div>;
}

function titleCase(value: string) { return value ? value.charAt(0).toUpperCase() + value.slice(1).toLowerCase() : "Unknown"; }
function relativeAge(value: string) {
  const seconds = Math.max(0, Math.floor((Date.now() - new Date(value).getTime()) / 1000));
  if (seconds < 60) return `${seconds}s ago`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)}m ago`;
  return `${Math.floor(seconds / 3600)}h ago`;
}
function formatUptime(seconds?: number | null) {
  if (seconds == null) return "Unavailable";
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  return `${days ? `${days}d ` : ""}${hours}h ${minutes}m`;
}

function brokerHealthExplanation(value: BrokerStatus | undefined, unavailable: boolean) {
  if (unavailable) return "The latest broker snapshot is unavailable.";
  if (!value) return "Checking the broker health snapshot.";
  const reasons: string[] = [];
  if (value.deliveryIncidents > 0) reasons.push(`${value.deliveryIncidents} ${value.deliveryIncidents === 1 ? "delivery incident requires" : "delivery incidents require"} investigation`);
  if (value.connectedConsumers < value.expectedConsumers) reasons.push(`${value.expectedConsumers - value.connectedConsumers} expected ${value.expectedConsumers - value.connectedConsumers === 1 ? "consumer is" : "consumers are"} disconnected`);
  if (value.vpnState.toLowerCase() !== "up") reasons.push(`the ${value.messageVpn} message VPN is ${value.vpnState}`);
  return reasons.length ? `${reasons.join("; ")}.` : "The broker, message VPN, and expected consumers are healthy.";
}
