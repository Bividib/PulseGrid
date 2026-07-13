import { createContext, useCallback, useContext, useEffect, type ReactNode } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { authApi } from "../api/auth";
import type { User } from "../api/contracts";
import { qk } from "../lib/queryKeys";
import { AUTH_REQUIRED_EVENT, resetCsrf } from "../api/client";
type Auth = {
  user: User | null;
  loading: boolean;
  refresh: () => Promise<void>;
  logout: () => Promise<void>;
};
const Context = createContext<Auth | null>(null);
export function AuthProvider({ children }: { children: ReactNode }) {
  const qc = useQueryClient();
  const query = useQuery({
    queryKey: qk.me,
    queryFn: authApi.me,
    retry: false,
  });
  const clearAuthentication = useCallback(async () => {
    resetCsrf();
    await qc.cancelQueries();
    qc.getMutationCache().clear();
    qc.removeQueries({ predicate: (cached) => cached.queryKey[0] !== "auth" });
    // Keep the observed identity query in the cache and update it in place.
    // QueryClient.clear() detaches the active observer and can leave the UI
    // rendering the previous user until the application is refreshed.
    qc.setQueryData(qk.me, null);
  }, [qc]);

  useEffect(() => {
    const handleAuthenticationRequired = () => void clearAuthentication();
    window.addEventListener(AUTH_REQUIRED_EVENT, handleAuthenticationRequired);
    return () => window.removeEventListener(AUTH_REQUIRED_EVENT, handleAuthenticationRequired);
  }, [clearAuthentication]);
  return (
    <Context.Provider
      value={{
        user: query.data ?? null,
        loading: query.isLoading,
        refresh: async () => {
          await qc.invalidateQueries({ queryKey: qk.me });
        },
        logout: async () => {
          try {
            await authApi.logout();
          } finally {
            await clearAuthentication();
          }
        },
      }}
    >
      {children}
    </Context.Provider>
  );
}
export function useAuth() {
  const value = useContext(Context);
  if (!value) throw new Error("AuthProvider missing");
  return value;
}
