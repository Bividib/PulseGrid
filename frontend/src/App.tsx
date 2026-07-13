import { createHashRouter, RouterProvider, Navigate } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { AuthProvider } from "./auth/AuthProvider";
import { RequireAuth } from "./auth/RequireAuth";
import { AppShell } from "./layout/AppShell";
import {
  LandingPage,
  SignInPage,
  RegisterPage,
  AuthCallbackPage,
} from "./pages/PublicPages";
import { JobsPage, HistoryPage } from "./pages/JobsPage";
import { CreateJobPage } from "./pages/CreateJobPage";
import { JobDetailPage } from "./pages/JobDetailPage";
import {
  ClustersPage,
  ClusterDetailPage,
  WorkersPage,
  WorkerDetailPage,
} from "./pages/TopologyPages";
import { SettingsPage } from "./pages/SettingsPage";
import { NotFoundPage } from "./pages/States";
import "./styles.css";
import "./pages/PublicPages.css";
const client = new QueryClient({
  defaultOptions: { queries: { staleTime: 5_000, retry: 1 } },
});
const router = createHashRouter([
  { path: "/", element: <LandingPage /> },
  { path: "/signin", element: <SignInPage /> },
  { path: "/register", element: <RegisterPage /> },
  { path: "/auth/callback", element: <AuthCallbackPage /> },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <AppShell />,
        children: [
          { path: "/jobs", element: <JobsPage /> },
          { path: "/jobs/:jobId", element: <JobDetailPage /> },
          { path: "/create", element: <CreateJobPage /> },
          { path: "/clusters", element: <ClustersPage /> },
          { path: "/clusters/:clusterId", element: <ClusterDetailPage /> },
          { path: "/workers", element: <WorkersPage /> },
          { path: "/workers/:workerId", element: <WorkerDetailPage /> },
          { path: "/history", element: <HistoryPage /> },
          { path: "/settings", element: <SettingsPage /> },
        ],
      },
    ],
  },
  { path: "/home", element: <Navigate to="/" replace /> },
  { path: "*", element: <NotFoundPage /> },
]);
export default function App() {
  return (
    <QueryClientProvider client={client}>
      <AuthProvider>
        <RouterProvider router={router} />
      </AuthProvider>
    </QueryClientProvider>
  );
}
