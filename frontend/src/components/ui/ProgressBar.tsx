export function ProgressBar({ value, max, label }: { value: number; max: number; label: string }) {
  const safeMax = Math.max(0, max); const percent = safeMax ? Math.min(100, Math.max(0, value / safeMax * 100)) : 0;
  return <div className="ui-progress"><div><span>{label}</span><b>{value} / {safeMax}</b></div><progress value={Math.min(Math.max(value, 0), safeMax)} max={safeMax || 1} aria-label={`${label}: ${Math.round(percent)}%`} /><small>{Math.round(percent)}%</small></div>;
}
