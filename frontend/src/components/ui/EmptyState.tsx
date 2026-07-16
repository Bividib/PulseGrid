import { Inbox } from "lucide-react";
import type { ReactNode } from "react";

export function EmptyState({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <section className="ui-empty"><span aria-hidden="true"><Inbox /></span><h2>{title}</h2>{description && <p>{description}</p>}{action}</section>;
}
