import type { ReactNode } from "react";

export type TabItem = { id: string; label: string; content: ReactNode };
export function Tabs({ items, active, onChange, label }: { items: TabItem[]; active: string; onChange: (id: string) => void; label: string }) {
  const selected = items.find((item) => item.id === active) ?? items[0];
  return <><div className="tabs" role="tablist" aria-label={label}>{items.map((item) => <button key={item.id} role="tab" aria-selected={item.id === selected?.id} onClick={() => onChange(item.id)}>{item.label}</button>)}</div><div role="tabpanel">{selected?.content}</div></>;
}
