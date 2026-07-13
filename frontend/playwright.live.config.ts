import { defineConfig, devices } from "@playwright/test";

const baseURL = process.env.PULSEGRID_LIVE_BASE_URL ?? "http://localhost:5173";

export default defineConfig({
  testDir: "./tests-live",
  fullyParallel: false,
  workers: 1,
  timeout: 240_000,
  expect: { timeout: 30_000 },
  forbidOnly: Boolean(process.env.CI),
  retries: 0,
  outputDir: "test-results/live",
  reporter: [
    ["list"],
    ["html", { open: "never", outputFolder: "playwright-report/live" }],
  ],
  globalSetup: "./tests-live/global-setup.ts",
  use: {
    baseURL,
    screenshot: "only-on-failure",
    trace: "retain-on-failure",
    video: "retain-on-failure",
  },
  projects: [
    {
      name: "live-full-stack-chromium",
      use: {
        ...devices["Desktop Chrome"],
        viewport: { width: 1440, height: 1000 },
      },
    },
  ],
});
