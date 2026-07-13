import { apiRequest, resetCsrf } from "./client";
import type { AuthOptions, User } from "./contracts";
export const authApi = {
  options: () => apiRequest<AuthOptions>("/api/auth/options"),
  me: () => apiRequest<User>("/api/auth/me"),
  login: async (email: string, password: string) => {
    const u = await apiRequest<User>("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ email, password }),
    });
    resetCsrf();
    return u;
  },
  register: async (displayName: string, email: string, password: string) => {
    const u = await apiRequest<User>("/api/auth/register", {
      method: "POST",
      body: JSON.stringify({ displayName, email, password }),
    });
    resetCsrf();
    return u;
  },
  logout: async () => {
    await apiRequest<void>("/api/auth/logout", { method: "POST" });
    resetCsrf();
  },
};
