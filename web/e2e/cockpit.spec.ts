import { test, expect } from "./fixtures";

test("starts in Demo Mode and renders the network topology", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByText("Demo Mode", { exact: true })).toBeVisible();
  await expect(page.getByText("Network Topology —", { exact: false })).toBeVisible();

  const flow = page.locator(".react-flow");
  for (const [id, label] of [
    ["bank-a", "bank-a"],
    ["bank-b", "bank-b"],
    ["finsim-hub", "FinSim Switch"],
  ]) {
    const node = flow.locator(`.react-flow__node[data-id="${id}"]`);
    await expect(node).toBeInViewport();
    await expect(node.getByText(label, { exact: true })).toBeVisible();
  }
  const edges = flow.locator(".react-flow__edge-path");
  await expect(edges).toHaveCount(2);
  for (const edge of await edges.all()) {
    await expect(edge).toBeVisible();
    await expect(edge).toHaveAttribute("d", /\S/);
    await expect.poll(() => edge.evaluate((path) => getComputedStyle(path).stroke))
      .not.toBe("none");
  }
});

test("submits a synthetic transfer and opens its trace", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: "Send Transfer" }).click();
  await expect(page).toHaveURL(/[?&]tx=[^&]+/);
  const transactionId = new URL(page.url()).searchParams.get("tx")!;
  await expect(page.getByText("COMPLETED", { exact: true }).first()).toBeVisible();

  await page.getByRole("button", { name: "Traces", exact: true }).last().click();
  await page.getByRole("button", { name: transactionId }).click();
  await expect(page.getByText(/Execution Trace \(\d+ events\)/)).toBeVisible();
  await expect(page.getByText(transactionId, { exact: true }).last()).toBeVisible();
});

test("navigates the mobile drawer and fits the topology", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");
  const menu = page.getByRole("button", { name: "Open menu" });
  await expect(menu).toBeVisible();
  await menu.click();
  await expect(menu).toHaveAttribute("aria-expanded", "true");
  const drawer = page.getByRole("complementary", { name: "Mobile navigation" });
  await drawer.getByRole("button", { name: "Network", exact: true }).click();
  await expect(menu).toHaveAttribute("aria-expanded", "false");
  await expect(page).toHaveURL(/[?&]tab=network/);
  await menu.click();
  await drawer.getByRole("button", { name: "Workbench", exact: true }).click();
  await expect(menu).toHaveAttribute("aria-expanded", "false");
  await expect(page.locator(".react-flow__node").first()).toBeInViewport();
  await expect(page.getByRole("button", { name: "Send Transfer" })).toBeVisible();
});

test("works when browser storage is denied", async ({ page }) => {
  await page.addInitScript(() => {
    for (const key of ["localStorage", "sessionStorage"]) {
      Object.defineProperty(window, key, {
        configurable: true,
        get() {
          throw new DOMException("Storage access denied", "SecurityError");
        },
      });
    }
  });
  await page.goto("/");
  await expect(page.getByText("Demo Mode", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Send Transfer" }).click();
  await expect(page).toHaveURL(/[?&]tx=[^&]+/);
  await expect(page.getByText("COMPLETED", { exact: true }).first()).toBeVisible();
  await expect(page.getByText(/Execution Trace \(\d+ events\)/)).toBeVisible();
});
