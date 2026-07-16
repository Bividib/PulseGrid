import type { ChangeEvent } from "react";
import { keyValueRow, MAX_ENV_FILE_BYTES, parseEnvText, type KeyValueRow } from "./envFile";

type Props = {
  rows: KeyValueRow[];
  onChange: (rows: KeyValueRow[]) => void;
  onError: (message: string) => void;
};

export function EnvironmentEditor({ rows, onChange, onError }: Props) {
  async function importFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    try {
      if (file.size > MAX_ENV_FILE_BYTES) throw new Error("Environment files must be 64 KB or smaller.");
      onChange(parseEnvText(await file.text()));
      onError("");
    } catch (error) {
      onError((error as Error).message);
    }
  }

  function update(id: string, field: "key" | "value", value: string) {
    onChange(rows.map((row) => row.id === id ? { ...row, [field]: value } : row));
  }

  return <section className="kv-editor" aria-labelledby="environment-heading">
    <div className="section-heading">
      <div><h3 id="environment-heading">Environment variables</h3><p>Import a local .env file or add editable rows. The file never leaves your browser.</p></div>
      <label className="file-button">Import .env<input type="file" accept=".env,text/plain" onChange={importFile} /></label>
    </div>
    {rows.length === 0 && <p className="inline-empty">No environment variables added.</p>}
    {rows.map((row, index) => <div className="kv-row" key={row.id}>
      <label>Key<span className="sr-only"> {index + 1}</span><input value={row.key} onChange={(e) => update(row.id, "key", e.target.value)} autoCapitalize="none" /></label>
      <label>Value<span className="sr-only"> {index + 1}</span><input value={row.value} onChange={(e) => update(row.id, "value", e.target.value)} /></label>
      <button type="button" className="remove-row" onClick={() => onChange(rows.filter((item) => item.id !== row.id))} aria-label={`Remove environment row ${index + 1}`}>Remove</button>
    </div>)}
    <div className="inline-actions"><button type="button" onClick={() => onChange([...rows, keyValueRow()])}>Add variable</button></div>
    <details className="advanced-import"><summary>Advanced paste</summary><label>Paste KEY=value lines<textarea aria-label="Paste environment variables" placeholder={'MODE=production\nDEBUG=false'} /></label><button type="button" onClick={(event) => {
      const textarea = event.currentTarget.parentElement?.querySelector("textarea");
      try { onChange(parseEnvText(textarea?.value ?? "")); onError(""); } catch (error) { onError((error as Error).message); }
    }}>Parse pasted values</button></details>
  </section>;
}
