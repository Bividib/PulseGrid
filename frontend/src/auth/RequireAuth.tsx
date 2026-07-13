import { Navigate, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "./AuthProvider";
export function RequireAuth() {
  const { user, loading } = useAuth();
  const l = useLocation();
  if (loading)
    return <main className="center-state">Checking your session…</main>;
  return user ? (
    <Outlet />
  ) : (
    <Navigate to="/signin" replace state={{ from: l.pathname + l.search }} />
  );
}
