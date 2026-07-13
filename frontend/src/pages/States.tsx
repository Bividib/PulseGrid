import { Link } from "react-router-dom";
export function Loading() {
  return (
    <div className="state" role="status">
      Loading…
    </div>
  );
}
export function ErrorState({ retry }: { retry: () => void }) {
  return (
    <div className="state error">
      <h2>Unable to load data</h2>
      <p>
        The service did not return a usable response. No demo data is shown.
      </p>
      <button onClick={retry}>Try again</button>
    </div>
  );
}
export function Empty({ text }: { text: string }) {
  return (
    <div className="state">
      <p>{text}</p>
    </div>
  );
}
export function NotFoundPage() {
  return (
    <main className="state">
      <h1>Page not found</h1>
      <Link to="/">Return home</Link>
    </main>
  );
}
