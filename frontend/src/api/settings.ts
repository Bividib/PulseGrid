import { apiRequest } from "./client";
import type { Settings, User } from "./contracts";
export const settingsApi = {
  get: () => apiRequest<Settings>("/api/settings"),
  save: (v: Settings) =>
    apiRequest<Settings>("/api/settings", {
      method: "PUT",
      body: JSON.stringify(v),
    }),
  profile: (displayName: string, avatarUrl: string | null) =>
    apiRequest<User>("/api/profile", {
      method: "PUT",
      body: JSON.stringify({ displayName, avatarUrl }),
    }),
  policies: () =>
    apiRequest<Record<string, { active: string; available: string[] }>>(
      "/api/scheduler/policies",
    ),
};
