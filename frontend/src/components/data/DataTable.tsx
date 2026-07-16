import type { KeyboardEvent, MouseEvent, ReactNode } from "react";

export type DataColumn<T> = {
  key: string;
  header: ReactNode;
  cell: (row: T) => ReactNode;
};
export function DataTable<T>({
  rows,
  columns,
  rowKey,
  caption,
  onRowActivate,
}: {
  rows: T[];
  columns: DataColumn<T>[];
  rowKey: (row: T) => string;
  caption: string;
  onRowActivate?: (row: T) => void;
}) {
  const activate = (event: MouseEvent | KeyboardEvent, row: T) => {
    if (!onRowActivate) return;
    if (
      (event.target as HTMLElement).closest(
        "a, button, input, select, details, summary",
      )
    )
      return;
    if ("key" in event && event.key !== "Enter" && event.key !== " ") return;
    if ("key" in event) event.preventDefault();
    onRowActivate(row);
  };
  return (
    <div
      className="table-wrap"
      tabIndex={0}
      role="region"
      aria-label={`${caption} table`}
    >
      <table>
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr>
            {columns.map((column) => (
              <th key={column.key} scope="col">
                {column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr
              className={onRowActivate ? "clickable-row" : undefined}
              tabIndex={onRowActivate ? 0 : undefined}
              key={rowKey(row)}
              onClick={(event) => activate(event, row)}
              onKeyDown={(event) => activate(event, row)}
            >
              {columns.map((column) => (
                <td key={column.key}>{column.cell(row)}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
