import { AlertTriangle, LoaderCircle, SearchX } from "lucide-react";
import { Link } from "react-router-dom";

export function Loading() {
  return <div className="state loading-state" role="status"><LoaderCircle aria-hidden="true" /><span>Loading…</span><div className="state-skeleton" aria-hidden="true"><i /><i /><i /></div></div>;
}

export function ErrorState({ retry }: { retry: () => void }) {
  return <div className="state error"><AlertTriangle aria-hidden="true" /><h2>Unable to load data</h2><p>The service did not return a usable response. No demo data is shown.</p><button onClick={retry}>Try again</button></div>;
}

export function Empty({ text }: { text: string }) {
  return <div className="state empty-state"><SearchX aria-hidden="true" /><p>{text}</p></div>;
}

export function NotFoundPage() {
  return <main className="state"><SearchX aria-hidden="true" /><h1>Page not found</h1><p>The requested PulseGrid route does not exist.</p><Link className="button" to="/">Return home</Link></main>;
}
