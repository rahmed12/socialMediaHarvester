import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { closingTags, readRoundMarker } from "./factory.ts";

const RENDERER = fileURLToPath(new URL("../../../.github/actions/render-issue", import.meta.url));

const jq = (program: string[], input: unknown) =>
  execFileSync("jq", ["-L", RENDERER, ...program], { input: JSON.stringify(input), encoding: "utf8" });

/** Comments as the factory and people write them, each with the tags its closing block holds. */
const SAMPLES = [
  { name: "a status comment", body: "Implementer run **success** — [logs](https://example.test).\n\n`factory:status`", tags: ["factory:status"] },
  {
    name: "several tags in one closing block",
    body: "Round 1 of 2: a fresh review checks f00dfee.\n\n`factory:status`\n`factory:round review agent:review`\n",
    tags: ["factory:status", "factory:round review agent:review"],
  },
  { name: "trailing whitespace and CRLF line ends", body: "Done.\r\n\r\n`factory:status`  \r\n\t\r\n", tags: ["factory:status"] },
  { name: "a comment only mentioning the tag", body: "Why does `factory:status` drop that comment?", tags: [] },
  { name: "a tag line above the comment's last lines", body: "`factory:status`\n\nmarks the status lines.", tags: [] },
  { name: "a quoted tag", body: "Reading the factory's comment:\n\n> `factory:status`", tags: [] },
  { name: "a reply after a quote", body: "> Implementer run **failed**.\n>\n> `factory:status`\n\nWhy did it fail?", tags: [] },
  { name: "a tag with more text on its line", body: "Done.\n\n`factory:status` for now", tags: [] },
  { name: "a tag line that isn't the factory's", body: "Done.\n\n`build:status`", tags: [] },
  {
    name: "a tag line above the factory's own blank line and tags",
    body: "The agent's summary.\n`factory:round review agent:review`\n\n`factory:status`",
    tags: ["factory:status"],
  },
  { name: "an empty comment", body: "", tags: [] },
];

const sample = (name: string) => SAMPLES.find((it) => it.name === name)?.body ?? assert.fail(`No sample ${name}`);

describe("a comment's closing block", () => {
  for (const { name, body, tags } of SAMPLES) {
    test(`${name}: ${tags.length ? tags.join(", ") : "no tags"}`, () => {
      assert.deepEqual(closingTags(body), tags);
    });
  }

  test("closing-tags.jq reads every sample as factory.ts does", () => {
    const read = JSON.parse(jq(["-c", 'include "closing-tags"; map(closing_tags)'], SAMPLES.map(({ body }) => body)));

    assert.deepEqual(read, SAMPLES.map(({ body }) => closingTags(body)));
  });

  test("every tag of a closing block is read, a round marker after a status tag included", () => {
    assert.deepEqual(readRoundMarker(sample("several tags in one closing block")), { kind: "review", label: "agent:review" });
  });
});

describe("the renderer's comment filter", () => {
  const comment = (body: string, login = "maintainer") => ({
    author: { login },
    authorAssociation: "OWNER",
    createdAt: "2026-12-23T10:00:00Z",
    body,
  });
  const render = (bodies: string[]) =>
    jq(["-r", "--arg", "kind", "Ticket", "-f", `${RENDERER}/issue.jq`], {
      number: 7,
      title: "A ticket",
      body: "The ticket.",
      comments: bodies.map((body) => comment(body)),
    });

  test("drops the factory's status comments", () => {
    assert.doesNotMatch(render([sample("a status comment")]), /Implementer run/);
  });

  test("keeps a comment that only mentions the tag", () => {
    assert.match(render([sample("a comment only mentioning the tag")]), /Why does `factory:status` drop that comment\?/);
  });

  test("keeps a comment ending with a quoted tag", () => {
    assert.match(render([sample("a quoted tag")]), /Reading the factory's comment:/);
  });

  test("keeps a reply after a quote", () => {
    assert.match(render([sample("a reply after a quote")]), /Why did it fail\?/);
  });
});
