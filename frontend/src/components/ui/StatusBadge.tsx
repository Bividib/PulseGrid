export function statusLabel(status: string) {
  return status === "DEAD_LETTER" ? "Failed" : status.replaceAll("_", " ");
}

export function StatusBadge({ status, label }: { status: string; label?: string }) {
  return <span className={`status ${status.toLowerCase()}`}>{label ?? statusLabel(status)}</span>;
}
