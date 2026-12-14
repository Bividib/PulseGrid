import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Check, ChevronLeft, ChevronRight, CirclePlus, DoorOpen, Eye, Search, SlidersHorizontal, X } from "lucide-react";
import { useDeferredValue, useEffect, useState } from "react";
import { topologyApi } from "../../api/topology";
import { formatDateTime } from "../../lib/format";
import { qk } from "../../lib/queryKeys";

type Scope = "cluster" | "worker";

function ActivityIcon({ type }: { type: string }) {
  if (type.includes("ROUTING")) return <Eye size={15} />;
  if (type.includes("ADDED") || type.includes("CREATED") || type.includes("STARTED")) return <CirclePlus size={15} />;
  if (type.includes("UPDATED") || type.includes("SAVED")) return <SlidersHorizontal size={15} />;
  return <DoorOpen size={15} />;
}

export function ConfigurationActivityTable({ scope, scopeId, number = 4 }: {
  scope: Scope;
  scopeId: string;
  number?: number;
}) {
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const deferredSearch = useDeferredValue(search.trim());
  useEffect(() => setPage(0), [deferredSearch]);
  const query = useQuery({
    queryKey: qk.configurationActivity(scope, scopeId, deferredSearch, page),
    queryFn: () => scope === "cluster"
      ? topologyApi.clusterConfigurationActivity(scopeId, deferredSearch, page)
      : topologyApi.workerConfigurationActivity(scopeId, deferredSearch, page),
    placeholderData: keepPreviousData,
  });
  const value = query.data;
  const start = value && value.totalItems ? value.page * value.size + 1 : 0;
  const end = value && value.items.length ? Math.min(value.totalItems, start + value.items.length - 1) : 0;
  return (
    <section className="configuration-card configuration-activity">
      <header className="configuration-activity-header">
        <div>
          <h2 className="configuration-title"><span>{number}</span>Recent Configuration Activity</h2>
          <p>Search and review every recorded configuration change.</p>
        </div>
        <label className="configuration-activity-search">
          <Search size={15} aria-hidden="true" />
          <input
            aria-label="Search configuration activity"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            placeholder="Search events or people"
          />
          {search && <button type="button" aria-label="Clear activity search" onClick={() => setSearch("")}><X size={14} /></button>}
        </label>
      </header>
      <div className="configuration-activity-list" aria-busy={query.isFetching}>
        {query.isError ? <p className="form-error">Configuration activity could not be loaded.</p>
          : !value ? <p className="activity-empty">Loading configuration activity…</p>
          : value.items.length === 0 ? <p className="activity-empty">No matching configuration events.</p>
          : value.items.map((item) => (
            <article key={item.activityId}>
              <Check className="activity-check" size={14} />
              <time>{formatDateTime(item.createdAt)}</time>
              <ActivityIcon type={item.type} />
              <span><b>{item.description}</b><small>{item.type.toLowerCase().replaceAll("_", " ")}</small></span>
              <small>{item.actor}</small>
            </article>
          ))}
      </div>
      <footer className="configuration-activity-footer">
        <span>{value ? `Showing ${start} to ${end} of ${value.totalItems} events` : "Loading events"}</span>
        <div>
          <button type="button" disabled={!value || value.page === 0} onClick={() => setPage(current => current - 1)}><ChevronLeft size={15} /> Previous</button>
          <b>Page {value && value.totalPages ? value.page + 1 : 0} of {value?.totalPages ?? 0}</b>
          <button type="button" disabled={!value || value.page + 1 >= value.totalPages} onClick={() => setPage(current => current + 1)}>Next <ChevronRight size={15} /></button>
        </div>
      </footer>
    </section>
  );
}
