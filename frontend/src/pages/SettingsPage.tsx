import { useEffect, useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { settingsApi } from "../api/settings";
import { topologyApi } from "../api/topology";
import { useAuth } from "../auth/AuthProvider";
import { qk } from "../lib/queryKeys";
import type { Settings } from "../api/contracts";
import { ErrorState, Loading } from "./States";
export function SettingsPage() {
  const { user, refresh } = useAuth();
  const qc = useQueryClient();
  const q = useQuery({ queryKey: qk.settings, queryFn: settingsApi.get });
  const policies = useQuery({
    queryKey: qk.policies,
    queryFn: settingsApi.policies,
  });
  const clusters = useQuery({
    queryKey: qk.clusters,
    queryFn: topologyApi.clusters,
  });
  const [v, setV] = useState<Settings | null>(null),
    [name, setName] = useState(user?.displayName ?? ""),
    [saved, setSaved] = useState("");
  useEffect(() => {
    if (q.data) setV(q.data);
  }, [q.data]);
  const save = useMutation({
    mutationFn: async () => {
      await settingsApi.profile(name, null);
      return settingsApi.save(v!);
    },
    onSuccess: async () => {
      await refresh();
      qc.invalidateQueries({ queryKey: qk.settings });
      setSaved("Settings saved.");
    },
  });
  if (q.isLoading || !v) return <Loading />;
  if (q.isError) return <ErrorState retry={() => q.refetch()} />;
  function submit(e: FormEvent) {
    e.preventDefault();
    save.mutate();
  }
  return (
    <main className="page">
      <h1>Settings</h1>
      <form onSubmit={submit}>
        {saved && <p role="status">{saved}</p>}
        <section className="panel">
          <h2>Profile</h2>
          <label>
            Display name
            <input
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
          <label>
            Email
            <input disabled value={user?.email ?? ""} />
          </label>
        </section>
        <section className="panel">
          <h2>Job Defaults</h2>
          <label>
            Region mode
            <select
              value={v.defaultRegionMode}
              onChange={(e) =>
                setV({ ...v, defaultRegionMode: e.target.value })
              }
            >
              <option>ANY</option>
              <option>PREFER</option>
              <option>REQUIRE</option>
            </select>
          </label>
          <label>
            Preferred region
            <select
              value={v.defaultPreferredRegion ?? ""}
              onChange={(e) =>
                setV({ ...v, defaultPreferredRegion: e.target.value || null })
              }
            >
              <option value="">None</option>
              {clusters.data?.map((c) => (
                <option key={c.region}>{c.region}</option>
              ))}
            </select>
          </label>
          <label>
            Timeout seconds
            <input
              type="number"
              min="1"
              value={v.defaultTimeoutSeconds}
              onChange={(e) =>
                setV({ ...v, defaultTimeoutSeconds: +e.target.value })
              }
            />
          </label>
          <label>
            Maximum retries
            <input
              type="number"
              min="0"
              value={v.defaultMaxRetries}
              onChange={(e) =>
                setV({ ...v, defaultMaxRetries: +e.target.value })
              }
            />
          </label>
        </section>
        <section className="panel">
          <h2>Diagnostics</h2>
          <p>API reachable</p>
          {policies.data &&
            Object.entries(policies.data).map(([k, x]) => (
              <p key={k}>
                {k}: <b>{x.active}</b>
              </p>
            ))}
        </section>
        <div className="actions">
          <button
            type="button"
            onClick={() => {
              setV(q.data!);
              setName(user?.displayName ?? "");
            }}
          >
            Cancel
          </button>
          <button className="button" disabled={save.isPending}>
            Save
          </button>
        </div>
      </form>
    </main>
  );
}
