import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

const packageJson = JSON.parse(readFileSync("package.json", "utf8")) as {
  scripts?: Record<string, string>;
};

describe("startup configuration", () => {
  it("builds before starting so a clean checkout can run npm start", () => {
    expect(packageJson.scripts?.prestart).toBe("npm run build");
  });
});
