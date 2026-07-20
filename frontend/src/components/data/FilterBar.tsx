import type { FormHTMLAttributes } from "react";

export function FilterBar(props: FormHTMLAttributes<HTMLFormElement>) {
  return <form className="filters ui-filter-bar" {...props} />;
}
