import type { HTMLAttributes, ReactNode } from "react";

export function Card({ title, actions, className = "", children, ...props }: HTMLAttributes<HTMLElement> & { title?: ReactNode; actions?: ReactNode }) {
  return <section className={`ui-card ${className}`.trim()} {...props}>{(title || actions) && <header><h2>{title}</h2>{actions}</header>}{children}</section>;
}
