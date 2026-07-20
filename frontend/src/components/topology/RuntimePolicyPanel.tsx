import { useEffect, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import {
  administrationApi,
  type RuntimePolicies,
} from "../../api/administration";
export function RuntimePolicyPanel() {
  const query = useQuery({
    queryKey: ["runtime-policies"],
    queryFn: administrationApi.policies,
  });
  const [value, setValue] = useState<RuntimePolicies | null>(null);
  useEffect(() => {
    if (query.data) setValue(query.data);
  }, [query.data]);
  const save = useMutation({
    mutationFn: administrationApi.savePolicies,
    onSuccess: setValue,
  });
  if (query.isLoading || !value)
    return (
      <section className="panel runtime-policy-panel">
        <h2>Runtime scheduler policies</h2>
        <p>Loading runtime configuration…</p>
      </section>
    );
  return (
    <section className="panel runtime-policy-panel">
      <h2>Runtime scheduler policies</h2>
      <p>
        Changes affect future selection decisions only. Durable job and attempt
        history is never rewritten.
      </p>
      <div className="form-grid">
        <label>
          Job selection
          <select
            value={value.jobPolicy}
            onChange={(e) => setValue({ ...value, jobPolicy: e.target.value })}
          >
            <option value="fifo">FIFO</option>
            <option value="priority-aging">Priority aging</option>
            <option value="shortest-job-first">Shortest job first</option>
            <option value="least-slack">Least slack</option>
          </select>
        </label>
        <label>
          Cluster selection
          <select
            value={value.clusterPolicy}
            onChange={(e) =>
              setValue({ ...value, clusterPolicy: e.target.value })
            }
          >
            <option value="best-fit">Best fit</option>
          </select>
        </label>
        <label>
          Local placement
          <select
            value={value.localPolicy}
            onChange={(e) =>
              setValue({ ...value, localPolicy: e.target.value })
            }
          >
            <option value="least-loaded">Least loaded</option>
            <option value="best-fit">Best fit</option>
            <option value="spread">Spread</option>
          </select>
        </label>
      </div>
      <p>Revision {value.revision}</p>
      {save.isError && (
        <p className="form-error" role="alert">
          Policy revision changed or the selection is invalid. Refresh before
          retrying.
        </p>
      )}
      <button
        className="button runtime-policy-apply"
        type="button"
        disabled={save.isPending}
        onClick={() => {
          if (confirm("Apply these policies to future scheduler decisions?"))
            save.mutate(value);
        }}
      >
        Apply runtime policies
      </button>
    </section>
  );
}
