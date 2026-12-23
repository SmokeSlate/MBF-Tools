// Run from the patched mbf-site directory after pnpm install.
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { createRequire } = require("node:module");
const site = createRequire(process.cwd() + "/package.json");
const ts = site("typescript");

// Exercise the pinned frontend's selectors without loading React, CSS or WebUSB.
const source = readFileSync("src/components/ModRepoBrowser.tsx", "utf8");
const start = source.indexOf("function prepareModRepoForDisplay");
assert.ok(start >= 0, "ModRepoBrowser selectors moved");
const code = ts.transpile(source.slice(start), { target: ts.ScriptTarget.ES2020 });
const select = new Function("semverGt", "repo", "mods", code +
    "\nreturn prepareModRepoForDisplay(latestVersions(repo, mods), mods)");
const id = "beatsaber-hook";
const globalRepo = { [id]: Object.fromEntries(["6.4.2", "9.5.2", "10.0.0"].map(version =>
    [version, { id, version, global: true }])) };
const gameRepo = { [id]: { "9.5.3": { id, version: "9.5.3" } } };

function visible(repo, version, is_core = false) {
    const mods = version ? [{ id, version, is_core }] : [];
    return select(site("semver").gt, repo, mods).map(row => row.mod.version);
}

assert.deepEqual(visible(gameRepo), ["9.5.3"]);
assert.deepEqual(visible(globalRepo), []);
assert.deepEqual(visible(gameRepo, "9.5.1", true), ["9.5.3"]);
assert.deepEqual(visible(globalRepo, "9.5.1", true), []);
assert.deepEqual(visible(globalRepo, "9.5.1"), ["9.5.2"]);
assert.deepEqual(visible(globalRepo, "6.4.1"), ["6.4.2"]);
assert.deepEqual(visible(globalRepo, "6.4.2"), []);
