import { readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";

const html = readFileSync(new URL("../index.html", import.meta.url), "utf8");

test("the friends page is branded Baanto", () => {
  assert.match(html, /Baanto/);
  assert.doesNotMatch(html, /SumBuddy/);
  assert.doesNotMatch(html, /sumbuddy/);
  assert.doesNotMatch(html, /xpense/);
});

test("the friends page talks to Supabase with the publishable key only", () => {
  assert.match(html, /xkhwlmkabjqmlsmpejhp\.supabase\.co/);
  assert.match(html, /sb_publishable_/);
  assert.match(html, /rpc\/public_link/);
  assert.doesNotMatch(html, /service_role/);
  assert.doesNotMatch(html, /workers\.dev/);
});
