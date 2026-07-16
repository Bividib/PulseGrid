import { useEffect, useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { operationsApi } from "../api/operations";
import {
  notificationsApi,
  type NotificationPreferences,
} from "../api/notifications";
import { settingsApi } from "../api/settings";
import { topologyApi } from "../api/topology";
import { useAuth } from "../auth/AuthProvider";
import type { Settings } from "../api/contracts";
import { StatusBadge } from "../components/ui/StatusBadge";
import { useRealtime } from "../hooks/useRealtime";
import { qk } from "../lib/queryKeys";
import { ErrorState, Loading } from "./States";
import { RuntimePolicyPanel } from "../components/topology/RuntimePolicyPanel";
import { formatTime } from "../lib/format";

export function SettingsPage() {
  const { user, refresh } = useAuth();
  const realtime = useRealtime(user);
  const qc = useQueryClient();
  const query = useQuery({ queryKey: qk.settings, queryFn: settingsApi.get });
  const policies = useQuery({
    queryKey: qk.policies,
    queryFn: settingsApi.policies,
  });
  const clusters = useQuery({
    queryKey: qk.clusters,
    queryFn: topologyApi.clusters,
  });
  const summary = useQuery({
    queryKey: ["dashboard-summary"],
    queryFn: operationsApi.summary,
  });
  const preferenceQuery = useQuery({
    queryKey: ["notification-preferences"],
    queryFn: notificationsApi.preferences,
  });
  const [value, setValue] = useState<Settings | null>(null);
  const [name, setName] = useState(user?.displayName ?? "");
  const [feedback, setFeedback] = useState("");
  const [notificationPreferences, setNotificationPreferences] =
    useState<NotificationPreferences | null>(null);
  useEffect(() => {
    if (query.data) setValue({ ...query.data, theme: "light" });
  }, [query.data]);
  useEffect(() => {
    if (preferenceQuery.data) setNotificationPreferences(preferenceQuery.data);
  }, [preferenceQuery.data]);
  const save = useMutation({
    mutationFn: async () => {
      await settingsApi.profile(name.trim(), null);
      if (notificationPreferences)
        await notificationsApi.savePreferences(notificationPreferences);
      return settingsApi.save(value!);
    },
    onSuccess: async () => {
      await refresh();
      qc.invalidateQueries({ queryKey: qk.settings });
      setFeedback("Settings saved.");
    },
    onError: () =>
      setFeedback(
        "Settings could not be saved. Review the values and try again.",
      ),
  });
  if (query.isLoading || !value) return <Loading />;
  if (query.isError) return <ErrorState retry={() => query.refetch()} />;
  function submit(event: FormEvent) {
    event.preventDefault();
    setFeedback("");
    save.mutate();
  }
  function reset() {
    setValue(query.data!);
    setName(user?.displayName ?? "");
    setFeedback("Changes discarded.");
  }
  return (
    <main className="page settings-page">
      <header className="page-title">
        <div>
          <h1>Settings</h1>
          <p>
            Profile, submission defaults, and read-only runtime diagnostics.
          </p>
        </div>
      </header>
      <form onSubmit={submit}>
        {feedback && (
          <p
            className={save.isError ? "form-error" : "success-notice"}
            role="status"
          >
            {feedback}
          </p>
        )}
        <section className="panel profile-card">
          <div className="profile-avatar" aria-hidden="true">
            {user?.displayName?.slice(0, 2).toUpperCase() ?? "PG"}
          </div>
          <div>
            <h2>Profile</h2>
            <p>Your authenticated identity for owner-scoped job records.</p>
          </div>
          <label>
            Display name
            <input
              required
              minLength={2}
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
          </label>
          <label>
            Email
            <input disabled value={user?.email ?? ""} />
          </label>
        </section>
        <section className="panel">
          <h2>Job Defaults</h2>
          <p>Applied to new jobs before any restored draft or clone values.</p>
          <div className="form-grid">
            <label>
              Region mode
              <select
                value={value.defaultRegionMode}
                onChange={(event) =>
                  setValue({ ...value, defaultRegionMode: event.target.value })
                }
              >
                <option>ANY</option>
                <option>PREFER</option>
                <option>REQUIRE</option>
              </select>
              <small>
                ANY selects any feasible region; PREFER may fall back; REQUIRE
                cannot.
              </small>
            </label>
            <label>
              Preferred region
              <select
                disabled={value.defaultRegionMode === "ANY"}
                value={value.defaultPreferredRegion ?? ""}
                onChange={(event) =>
                  setValue({
                    ...value,
                    defaultPreferredRegion: event.target.value || null,
                  })
                }
              >
                <option value="">None</option>
                {clusters.data?.map((cluster) => (
                  <option key={cluster.region}>{cluster.region}</option>
                ))}
              </select>
            </label>
            <label>
              Timeout seconds
              <input
                type="number"
                min="1"
                value={value.defaultTimeoutSeconds}
                onChange={(event) =>
                  setValue({
                    ...value,
                    defaultTimeoutSeconds: +event.target.value,
                  })
                }
              />
            </label>
            <label>
              Maximum retries
              <input
                type="number"
                min="0"
                value={value.defaultMaxRetries}
                onChange={(event) =>
                  setValue({ ...value, defaultMaxRetries: +event.target.value })
                }
              />
            </label>
          </div>
        </section>
        <section className="panel">
          <h2>Diagnostics</h2>
          <div className="diagnostic-grid">
            <article>
              <StatusBadge
                status={
                  summary.isSuccess
                    ? "HEALTHY"
                    : summary.isError
                      ? "UNHEALTHY"
                      : "REGISTERED"
                }
                label={
                  summary.isSuccess
                    ? "REACHABLE"
                    : summary.isError
                      ? "UNAVAILABLE"
                      : "CHECKING"
                }
              />
              <h3>Authenticated API</h3>
              <p>
                {summary.data
                  ? `Snapshot generated ${formatTime(summary.data.generatedAt)}.`
                  : "Checking the bounded summary endpoint."}
              </p>
            </article>
            <article>
              <StatusBadge
                status={
                  realtime === "connected"
                    ? "HEALTHY"
                    : realtime === "disconnected"
                      ? "DEGRADED"
                      : "REGISTERED"
                }
                label={realtime.toUpperCase()}
              />
              <h3>Realtime socket</h3>
              <p>Advisory live refresh; REST snapshots remain authoritative.</p>
            </article>
            {policies.data &&
              Object.entries(policies.data).map(([key, policy]) => (
                <article key={key}>
                  <StatusBadge status="HEALTHY" label="ACTIVE" />
                  <h3>{key} scheduler</h3>
                  <p>
                    <b>{policy.active}</b> · configured at startup
                  </p>
                </article>
              ))}
          </div>
        </section>
        <section className="panel">
          <h2>Appearance</h2>
          <p>
            PulseGrid uses the bright operational theme shown in the product
            reference.
          </p>
        </section>
        {notificationPreferences && (
          <section className="panel">
            <h2>Dashboard notifications</h2>
            <p>
              These preferences affect the in-product list only; no email or
              push delivery is implied.
            </p>
            <div className="preference-grid">
              {(
                [
                  ["succeeded", "Succeeded jobs"],
                  ["failed", "Failed, timed-out, or dead-lettered jobs"],
                  ["retrying", "Retrying jobs"],
                  ["cancelled", "Cancelled jobs"],
                  [
                    "administrativeOperations",
                    "Administrative-operation completion",
                  ],
                ] as const
              ).map(([key, label]) => (
                <label key={key}>
                  <input
                    type="checkbox"
                    checked={notificationPreferences[key]}
                    onChange={(event) =>
                      setNotificationPreferences({
                        ...notificationPreferences,
                        [key]: event.target.checked,
                      })
                    }
                  />
                  {label}
                </label>
              ))}
            </div>
          </section>
        )}
        <RuntimePolicyPanel />
        <div className="actions">
          <button type="button" onClick={reset}>
            Cancel
          </button>
          <button className="button" disabled={save.isPending}>
            {save.isPending ? "Saving…" : "Save changes"}
          </button>
        </div>
      </form>
    </main>
  );
}
