import { request, type FullConfig } from "@playwright/test";

export default async function globalSetup(config: FullConfig) {
  const baseURL = config.projects[0]?.use.baseURL;
  if (typeof baseURL !== "string") {
    throw new Error("The live Playwright project requires PULSEGRID_LIVE_BASE_URL.");
  }

  const client = await request.newContext({ baseURL });
  try {
    const options = await client.get("/api/auth/options", { timeout: 15_000 });
    if (!options.ok()) {
      throw new Error(
        `PulseGrid is not ready at ${baseURL}: /api/auth/options returned ${options.status()}. ` +
          "Start the complete stack with pulsegrid.ps1 before running this suite.",
      );
    }

    const body = (await options.json()) as { registration?: boolean };
    if (body.registration !== true) {
      throw new Error(
        "The live full-stack suite requires local registration to be enabled; it never uses external OAuth.",
      );
    }
  } catch (error) {
    if (error instanceof Error && error.message.startsWith("PulseGrid")) throw error;
    throw new Error(
      `PulseGrid is not reachable at ${baseURL}. Start the complete stack with pulsegrid.ps1 before running this suite.`,
      { cause: error },
    );
  } finally {
    await client.dispose();
  }
}
