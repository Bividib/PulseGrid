import { useEffect, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Check, Save, ShieldCheck } from "lucide-react";
import { administrationApi, type RuntimePolicies } from "../../api/administration";

export function RuntimePolicyPanel() {
  const query = useQuery({ queryKey: ["runtime-policies"], queryFn: administrationApi.policies });
  const [value, setValue] = useState<RuntimePolicies | null>(null);
  useEffect(() => { if (query.data) setValue(query.data); }, [query.data]);
  const save = useMutation({ mutationFn: administrationApi.savePolicies, onSuccess: setValue });
  return <section className="settings-card runtime-policy-panel">
    <header><span className="settings-card-icon"><ShieldCheck size={20} /></span><div><h2>Runtime scheduler policies</h2><p>Control how future work is selected and placed.</p></div></header>
    {query.isError ? <div className="settings-inline-error"><p>Runtime policies could not be loaded.</p><button type="button" onClick={() => query.refetch()}>Retry</button></div> : !value ? <p className="settings-muted">Loading runtime configuration…</p> : <>
      <div className="runtime-policy-fields">
        <label>Job selection<select value={value.jobPolicy} onChange={event => setValue({ ...value, jobPolicy: event.target.value })}><option value="fifo">FIFO</option><option value="priority-aging">Priority aging</option><option value="shortest-job-first">Shortest job first</option><option value="least-slack">Least slack</option></select></label>
        <label>Cluster selection<select value={value.clusterPolicy} onChange={event => setValue({ ...value, clusterPolicy: event.target.value })}><option value="best-fit">Best fit</option><option value="spread">Spread</option></select></label>
        <label>Local placement<select value={value.localPolicy} onChange={event => setValue({ ...value, localPolicy: event.target.value })}><option value="least-loaded">Least loaded</option><option value="best-fit">Best fit</option><option value="spread">Spread</option></select></label>
      </div>
      <p className="settings-muted">Changes affect future scheduling decisions only.</p>
      <footer>{save.isError ? <span className="settings-feedback error">Policies could not be applied.</span> : save.isSuccess ? <span className="settings-feedback success"><Check size={13} /> Applied</span> : <span />}<button className="primary runtime-policy-apply" type="button" disabled={save.isPending} onClick={() => save.mutate(value)}><Save size={15} /> {save.isPending ? "Applying…" : "Apply policies"}</button></footer>
    </>}
  </section>;
}
