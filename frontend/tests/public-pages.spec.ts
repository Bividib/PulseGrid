import { expect, test } from "@playwright/test";

test.beforeEach(async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.route("**/api/jobs", (route) => route.fulfill({ contentType: "application/json", json: [] }));
  await page.route("**/api/clusters", (route) => route.fulfill({ contentType: "application/json", json: [] }));
  await page.route("**/api/workers", (route) => route.fulfill({ contentType: "application/json", json: [] }));
  await page.routeWebSocket("**/ws", (socket) => socket.close());
});

async function expectNoHorizontalOverflow(page: import("@playwright/test").Page) {
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth > document.documentElement.clientWidth
  );
  expect(overflow).toBe(false);
}

test("landing page matches the public PulseGrid experience", async ({ page }, testInfo) => {
  await page.goto("/#/");

  await expect(page.getByRole("heading", {
    name: "Personal distributed job scheduling, built for learning and experimentation."
  })).toBeVisible();
  await expect(page.getByText("Search & inspect")).toBeVisible();
  await expect(page.getByText("Scheduling strategies")).toBeVisible();
  await expect(page.getByText("See how jobs flow and where they run.")).toBeVisible();
  await expect(page.getByText("Java 21").first()).toBeVisible();
  await expect(page.locator(".tech-track svg")).toHaveCount(18);
  await expect(page.locator(".flow-packet")).toHaveCount(14);
  await expect(page.locator(".flow-column .dot")).toHaveCount(0);
  await expect(page.locator(".flow-column header")).toHaveCount(4);
  const packetsUseTheirVisiblePath = await page.locator(".flow-lines svg").evaluateAll((groups) =>
    groups.every((group) => {
      const paths = [...group.querySelectorAll("path")];
      return [...group.querySelectorAll("animateMotion")].every(
        (motion, index) => motion.getAttribute("path") === paths[index]?.getAttribute("d")
      );
    })
  );
  expect(packetsUseTheirVisiblePath).toBe(true);
  await expectNoHorizontalOverflow(page);

  await testInfo.attach(`landing-${testInfo.project.name}`, {
    body: await page.screenshot({ fullPage: true }),
    contentType: "image/png"
  });
});

test("landing navigation opens authentication pages", async ({ page }) => {
  await page.goto("/#/");
  if (test.info().project.name.includes("mobile")) {
    await page.getByRole("navigation").getByRole("button", { name: "Get started", exact: true }).click();
    await expect(page.getByRole("heading", { name: "Create your account" })).toBeVisible();
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
  } else {
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
  }
  await expect(page.getByRole("heading", { name: "Sign in to your account" })).toBeVisible();

  await page.getByRole("button", { name: "Create an account" }).click();
  await expect(page.getByRole("heading", { name: "Create your account" })).toBeVisible();
});

test("sign-in page supports password reveal and submission", async ({ page }, testInfo) => {
  await page.goto("/#/signin");
  await expect(page.getByRole("heading", { name: "Sign in to your account" })).toBeVisible();
  await expect(page.locator(".worker-mini-card")).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Continue with Google" }).locator("svg")).toBeVisible();
  await expect(page.getByRole("button", { name: "Continue with GitHub" }).locator("svg")).toBeVisible();

  const password = page.getByPlaceholder("Enter your password");
  await password.fill("pulsegrid-demo");
  await expect(password).toHaveAttribute("type", "password");
  await page.getByRole("button", { name: "Show password" }).click();
  await expect(password).toHaveAttribute("type", "text");
  await expectNoHorizontalOverflow(page);

  await testInfo.attach(`signin-${testInfo.project.name}`, {
    body: await page.screenshot({ fullPage: true }),
    contentType: "image/png"
  });

  await page.getByPlaceholder("you@example.com").fill("dev@pulsegrid.local");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Jobs", exact: true })).toBeVisible();
});

test("registration page is responsive and enters the dashboard", async ({ page }, testInfo) => {
  await page.goto("/#/register");
  await expect(page.getByRole("heading", { name: "Create your account" })).toBeVisible();
  await expect(page.getByText("Company / organization")).toHaveCount(0);
  await expect(page.getByText("Work email")).toHaveCount(0);

  await page.getByPlaceholder("Enter your full name").fill("Ada Lovelace");
  await page.getByPlaceholder("you@example.com").fill("ada@pulsegrid.local");
  await page.getByPlaceholder("Create a strong password").fill("PulseGrid!2026");
  await page.getByPlaceholder("Confirm your password").fill("PulseGrid!2026");
  await expectNoHorizontalOverflow(page);

  await testInfo.attach(`registration-${testInfo.project.name}`, {
    body: await page.screenshot({ fullPage: true }),
    contentType: "image/png"
  });

  await page.getByRole("button", { name: "Create account", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Jobs", exact: true })).toBeVisible();
});
