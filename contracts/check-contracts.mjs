import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const temporary = mkdtempSync(join(tmpdir(), "anime-shuffle-contracts-"));
try {
  for (const reference of ["contracts", "parity"]) {
    const candidate = join(temporary, `${reference}.json`);
    execFileSync(process.execPath, [`contracts/generate-${reference}.mjs`, candidate], {
      stdio: "inherit",
    });
    const reviewed = JSON.parse(readFileSync(`contracts/fixtures/${reference}-v1.json`, "utf8"));
    const generated = JSON.parse(readFileSync(candidate, "utf8"));
    const { source: reviewedSource, ...reviewedBehavior } = reviewed;
    const { source: generatedSource, ...generatedBehavior } = generated;
    assert.deepEqual(generatedBehavior, reviewedBehavior, `${reference} behavior changed`);
    console.log(`${reference}: behavior matches (${reviewedSource} → ${generatedSource})`);
  }
} finally {
  rmSync(temporary, { recursive: true, force: true });
}
