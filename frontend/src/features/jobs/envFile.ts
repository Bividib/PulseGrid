export type KeyValueRow = { id: string; key: string; value: string };

export const MAX_ENV_FILE_BYTES = 64 * 1024;
export const MAX_ENV_ROWS = 200;

let rowSequence = 0;
export function keyValueRow(key = "", value = ""): KeyValueRow {
  rowSequence += 1;
  return { id: `row-${Date.now()}-${rowSequence}`, key, value };
}

export function parseEnvText(text: string): KeyValueRow[] {
  if (new TextEncoder().encode(text).byteLength > MAX_ENV_FILE_BYTES)
    throw new Error("Environment input must be 64 KB or smaller.");
  const rows: KeyValueRow[] = [];
  const keys = new Set<string>();
  for (const [index, raw] of text.replace(/^\uFEFF/, "").split(/\r?\n/).entries()) {
    const line = raw.trim();
    if (!line || line.startsWith("#")) continue;
    const separator = line.indexOf("=");
    if (separator < 1) throw new Error(`Line ${index + 1} must use KEY=value.`);
    const key = line.slice(0, separator).trim();
    if (!/^[A-Za-z_][A-Za-z0-9_]*$/.test(key))
      throw new Error(`Line ${index + 1} has an invalid environment key.`);
    if (keys.has(key)) throw new Error(`Duplicate environment key: ${key}.`);
    keys.add(key);
    let value = line.slice(separator + 1).trim();
    if (value.length >= 2 && value.startsWith("'") && value.endsWith("'"))
      value = value.slice(1, -1);
    else if (value.length >= 2 && value.startsWith('"') && value.endsWith('"'))
      value = value.slice(1, -1).replace(/\\n/g, "\n").replace(/\\r/g, "\r").replace(/\\"/g, '"').replace(/\\\\/g, "\\");
    rows.push(keyValueRow(key, value));
    if (rows.length > MAX_ENV_ROWS) throw new Error(`Environment input is limited to ${MAX_ENV_ROWS} rows.`);
  }
  return rows;
}

export function rowsToRecord(rows: KeyValueRow[], label: string): Record<string, string> {
  const result: Record<string, string> = {};
  for (const row of rows) {
    const key = row.key.trim();
    if (!key && !row.value) continue;
    if (!/^[A-Za-z_][A-Za-z0-9_.-]*$/.test(key)) throw new Error(`${label} key “${key || "blank"}” is invalid.`);
    if (key in result) throw new Error(`Duplicate ${label.toLowerCase()} key: ${key}.`);
    result[key] = row.value;
  }
  return result;
}

export function isLikelySecret(key: string) {
  return /(secret|token|password|passwd|api[_-]?key|credential|private[_-]?key)/i.test(key);
}
