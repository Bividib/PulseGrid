import { useState } from "react";
import { keyValueRow, type KeyValueRow } from "./envFile";

const COMMON_KEYS = ["project", "purpose", "workload", "environment", "team", "tier"];

export function TagEditor({ rows, onChange, suggestions = [] }: {
  rows: KeyValueRow[];
  onChange: (rows: KeyValueRow[]) => void;
  suggestions?: string[];
}) {
  const [key, setKey] = useState("");
  const [value, setValue] = useState("");
  const [error, setError] = useState("");
  const keys = [...new Set([...COMMON_KEYS, ...suggestions])];
  function add() {
    const normalized = key.trim();
    if (!/^[A-Za-z_][A-Za-z0-9_.-]*$/.test(normalized)) return setError("Enter a valid tag key.");
    if (rows.some((row) => row.key === normalized)) return setError(`Tag “${normalized}” is already selected.`);
    onChange([...rows, keyValueRow(normalized, value)]);
    setKey(""); setValue(""); setError("");
  }
  return <section className="tag-editor" aria-labelledby="tags-heading">
    <div className="section-heading"><div><h3 id="tags-heading">Tags</h3><p>Add searchable key/value metadata. Suggestions come only from your prior jobs.</p></div></div>
    <div className="tag-combobox">
      <label>Tag key<input list="tag-key-suggestions" value={key} onChange={(e) => setKey(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); add(); } }} /></label>
      <datalist id="tag-key-suggestions">{keys.map((item) => <option key={item} value={item} />)}</datalist>
      <label>Tag value<input value={value} onChange={(e) => setValue(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); add(); } }} /></label>
      <button type="button" onClick={add}>Add tag</button>
    </div>
    {error && <p className="field-error" role="alert">{error}</p>}
    <div className="tag-chips" role="list" aria-label="Selected tags">{rows.map((row) => <span className="tag-chip" role="listitem" key={row.id}>{row.key}={row.value}<button type="button" onClick={() => onChange(rows.filter((item) => item.id !== row.id))} aria-label={`Remove ${row.key} tag`}>×</button></span>)}</div>
  </section>;
}
