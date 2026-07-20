export function Pagination({ page, totalPages, onChange }: { page: number; totalPages: number; onChange: (page: number) => void }) {
  const pages = Math.max(totalPages, 1);
  return <nav className="pagination" aria-label="Pagination"><button disabled={page <= 0} onClick={() => onChange(page - 1)}>Previous</button><span>Page {page + 1} of {pages}</span><button disabled={page + 1 >= pages} onClick={() => onChange(page + 1)}>Next</button></nav>;
}
