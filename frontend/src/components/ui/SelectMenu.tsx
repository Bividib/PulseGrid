import type { SelectHTMLAttributes } from "react";

export function SelectMenu({ label, options, ...props }: SelectHTMLAttributes<HTMLSelectElement> & { label: string; options: Array<{ value: string; label: string }> }) {
  return <label className="ui-field"><span>{label}</span><select {...props}>{options.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}</select></label>;
}
