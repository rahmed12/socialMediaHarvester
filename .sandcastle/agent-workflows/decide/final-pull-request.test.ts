import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { finalDescription, type MergedPullRequest } from "./final-pull-request.ts";

const HEAD = "abcdef1000000000000000000000000000000000";
const at = (hour: number) => `2026-12-31T${String(hour).padStart(2, "0")}:00:00Z`;
const link = (pullRequest: number, comment: number) => `https://github.com/o/r/pull/${pullRequest}#issuecomment-${comment}`;
const picture = (n: number) => `https://github.com/user-attachments/assets/00000000-0000-4000-8000-00000000000${n}`;

const PASSED = "## Standards: PASS\nFine.\n\n## Spec: PASS\nMet.\n";
const byWorkflow = (verdict: string, commit = HEAD) =>
  `${verdict}\n---\n\nReviewed by the review workflow at ${commit} — [logs](https://github.com/o/r/actions/runs/1). This run\nsaw the diff.\n`;

/** A small pull request whose head was made at one o'clock, with these comments, one an hour from two o'clock on. */
const small = (number: number, title: string, bodies: string[] | null = [], head = HEAD): MergedPullRequest => ({
  number,
  title,
  conversation: bodies && {
    head: { oid: head, committedDate: at(1) },
    comments: bodies.map((body, i) => ({ url: link(number, i + 1), createdAt: at(i + 2), body })),
  },
});

const FIRST = small(801, "First ticket");
const SECOND = small(802, "Second ticket");
const describeIt = (description: string, merged = [SECOND, FIRST]) => finalDescription({ description, merged });
/** What is written once must be left alone by the same facts the next time. */
const written = (description: string, merged: MergedPullRequest[]) => {
  const { description: after } = describeIt(description, merged);
  assert.deepEqual(describeIt(after, merged), { description: after, changed: false });
  return after;
};
const listLine = (pullRequest: MergedPullRequest) => /^- \[ \] .*$/m.exec(written("Closes #100.\n", [pullRequest]))?.[0];

const OPENED = "Closes #100.\n\nEvery ticket of the spec.\n";
const FRESH = [
  "Closes #100.",
  "",
  "Every ticket of the spec.",
  "",
  "## Pull requests",
  "",
  "- [ ] #801 (no review)",
  "- [ ] #802 (no review)",
  "",
].join("\n");

describe("the final pull request's list", () => {
  test("follows what it opened with, and names every small pull request with a box; GitHub adds the titles", () => {
    assert.deepEqual(describeIt(OPENED), { description: FRESH, changed: true });
  });

  test("is left alone when it has them all", () => {
    assert.deepEqual(describeIt(FRESH), { description: FRESH, changed: false });
  });

  test("gets a later fix's pull request added, every tick and everything a person wrote kept", () => {
    const edited =
      FRESH.replace("- [ ] #801", "- [x] #801").replace("- [ ] #802", "- [X] #802").replaceAll("\n", "\r\n") +
      "\r\nMy note.\r\n";

    assert.deepEqual(describeIt(edited, [FIRST, SECOND, small(805, "A fix")]), {
      description: edited.replace("#802 (no review)\r\n", "#802 (no review)\r\n- [ ] #805 (no review)\n"),
      changed: true,
    });
  });

  test("does not take a longer number, or a mention outside the list, for one listed", () => {
    const { description } = describeIt(`${FRESH}\nSee #80.\n`, [FIRST, SECOND, small(80, "Early")]);

    assert.match(description, /^- \[ \] #80 \(no review\)$/m);
  });

  test("gets the list back when a person took it out", () => {
    assert.deepEqual(describeIt("Closes #100.").description, "Closes #100.\n\n## Pull requests\n\n- [ ] #801 (no review)\n- [ ] #802 (no review)\n");
  });

  test("loses the title of a line written before, only when it is exactly that title", () => {
    const old = "## Pull requests\r\n\r\n- [x] #801 First ticket\r\n- [ ] #802 Second ticket, look at the page\r\n- [ ] #7 Mine\r\n";

    assert.equal(
      written(old, [FIRST, SECOND]),
      "## Pull requests\r\n\r\n- [x] #801 (no review)\r\n- [ ] #802 (no review) Second ticket, look at the page\r\n- [ ] #7 Mine\r\n",
    );
  });
});

describe("a small pull request's reviews in the list", () => {
  test("the last one is linked with how it ended, and the earlier ones after it", () => {
    const failed = "## Standards: PASS\n\n## Spec: CHANGES REQUESTED\n";
    const bodies = [byWorkflow(PASSED), "Try 2 of 3: CI failed.", byWorkflow(failed), byWorkflow(PASSED)];

    assert.equal(
      listLine(small(801, "First ticket", bodies)),
      `- [ ] #801 ([review](${link(801, 4)}): passed; earlier: [1](${link(801, 1)}), [2](${link(801, 3)}))`,
    );
    assert.equal(
      listLine(small(801, "First ticket", bodies.slice(0, 3))),
      `- [ ] #801 ([review](${link(801, 3)}): changes requested; earlier: [1](${link(801, 1)}))`,
    );
  });

  test("one from a chat session counts the same", () => {
    const body = `Review of commit ${HEAD} against \`agent/spec-100\`. No findings.\n\n${PASSED}`;

    assert.equal(listLine(small(801, "First ticket", [body])), `- [ ] #801 ([review](${link(801, 1)}): passed)`);
  });

  test("one whose headings don't both say how it ended is linked without a result", () => {
    for (const body of ["## Standards\n\nFine.\n\n## Spec\n\nMet.\n", "## Standards: PASS\n", "## Standards: PASSABLE\n\n## Spec: PASS\n"]) {
      assert.equal(listLine(small(801, "First ticket", [body])), `- [ ] #801 ([review](${link(801, 1)}): no result given)`, body);
    }
  });

  test("a comment that only quotes a review is none", () => {
    for (const body of ["```text\n## Standards: PASS\n## Spec: PASS\n```\n", "> ## Standards: PASS\n", "Reviewed by the review workflow — [logs](x). No verdict."]) {
      assert.equal(listLine(small(801, "First ticket", [body])), "- [ ] #801 (no review)", body);
    }
  });

  test("a fence that opens on a list item hides what it quotes, and three backticks around a word open none", () => {
    const line = `- [ ] #801 ([review](${link(801, 1)}): passed)`;
    const quoted = "- ```sh\n  ## no heading\n  ```\n";
    for (const before of ["```x``` is wrong.\n", quoted, "1. ~~~\n   text\n   ~~~\n", "- ```sh\n  never closed, but the item ends\n\n"]) {
      assert.equal(listLine(small(801, "First ticket", [`## Standards: PASS\n${before}\n## Spec: PASS\n`])), line, before);
    }
    const shown = `- \`\`\`text\n  ![after](${picture(1)})\n  \`\`\`\n`;
    assert.doesNotMatch(written("Closes #100.", [small(801, "First ticket", [`${PASSED}${shown}`])]), /Screenshots/);
  });

  test("a last review of another commit than the one that merged says so, whatever earlier ones covered", () => {
    const other = "1234567000000000000000000000000000000000";
    const stale = `- [ ] #801 ([review](${link(801, 1)}): passed, but not of abcdef1, the commit that merged)`;

    assert.equal(listLine(small(801, "First ticket", [byWorkflow(PASSED, other)])), stale);
    assert.equal(listLine(small(801, "First ticket", [`Review of commit \`1234567\`.\n\n${PASSED}`])), stale);
    assert.match(listLine(small(801, "First ticket", [byWorkflow(PASSED), byWorkflow(PASSED, other)])) ?? "", /passed, but not of abcdef1/);
    assert.doesNotMatch(listLine(small(801, "First ticket", [`Review of commit abcdef1.\n\n${PASSED}`])) ?? "", /but not/);
  });

  test("the commit the workflow names counts, not one the agent wrote", () => {
    const agents = `Review of commit ${HEAD}.\n\n${PASSED}\nReviewed by the review workflow at ${HEAD}\n`;

    assert.match(listLine(small(801, "First ticket", [byWorkflow(agents, "1234567000000000000000000000000000000000")])) ?? "", /but not of abcdef1/);
  });

  test("a last review that names no commit doesn't cover one made after it", () => {
    const old = `${PASSED}\n---\n\nReviewed by the review workflow — [logs](x). This run\n`;
    const reviewed = small(801, "First ticket", [old]);
    const changedLater = { ...reviewed, conversation: { ...reviewed.conversation!, head: { oid: HEAD, committedDate: at(3) } } };

    assert.doesNotMatch(listLine(reviewed) ?? "", /but not/);
    assert.match(listLine(changedLater) ?? "", /but not of abcdef1/);
  });

  test("a new review replaces what the line said, and keeps the tick and a person's words after it", () => {
    const once = written("Closes #100.", [small(801, "First ticket", [byWorkflow(PASSED)])]);
    const noted = once.replace("- [ ]", "- [x]").replace("passed)", "passed) looked at it");

    assert.match(
      written(noted, [small(801, "First ticket", [byWorkflow(PASSED), byWorkflow(PASSED)])]),
      /^- \[x\] #801 \(\[review\]\(\S+-2\): passed; earlier: \[1\]\(\S+-1\)\) looked at it$/m,
    );
  });

  test("a person's words before what the line says stay there, and only what it says is replaced", () => {
    const noted = `## Pull requests\n\n- [x] #801 good ([review](${link(801, 1)}): passed), merged\n`;
    const twice = small(801, "First ticket", [byWorkflow(PASSED), byWorkflow(PASSED)]);

    assert.equal(
      written(noted, [twice]),
      `## Pull requests\n\n- [x] #801 good ([review](${link(801, 2)}): passed; earlier: [1](${link(801, 1)})), merged\n`,
    );
    assert.equal(describeIt(noted, [small(801, "First ticket", null)]).changed, false);
  });

  test("comments that could not be read are said so, but never replace what the line had", () => {
    const unread = small(801, "First ticket", null);
    const read = written("Closes #100.", [small(801, "First ticket", [byWorkflow(`${PASSED}\n![after](${picture(1)})\n`)])]);

    assert.equal(listLine(unread), "- [ ] #801 (its reviews could not be read)");
    assert.deepEqual(describeIt(read, [unread]), { description: read, changed: false });
  });
});

describe("the final pull request's screenshots", () => {
  const shown = (...pictures: number[]) => byWorkflow(`${PASSED}\n${pictures.map((n) => `![after](${picture(n)})`).join("\n")}\n`);

  test("are those of each last review, under their pull request", () => {
    assert.equal(
      written("Closes #100.\n", [small(802, "B", [shown(3)]), small(801, "A", [shown(0), shown(1, 2)]), small(803, "C", [byWorkflow(PASSED)])]).split("## Screenshots")[1],
      `\n\n- #801\n\n  ![after](${picture(1)})\n\n  ![after](${picture(2)})\n\n- #802\n\n  ![after](${picture(3)})\n`,
    );
  });

  test("come from the newest review that has some when the last took none, and say so", () => {
    assert.match(
      written("Closes #100.\n", [small(801, "A", [shown(0), shown(1), byWorkflow(PASSED)])]),
      new RegExp(`\n- #801 \\(from an \\[earlier review\\]\\(${link(801, 2)}\\)\\)\n\n  !\\[after\\]\\(${picture(1)}\\)\n$`),
    );
  });

  test("have no section when there are none", () => {
    assert.doesNotMatch(written(OPENED, [small(801, "A", [byWorkflow(PASSED)])]), /Screenshots/);
  });

  test("follow a newer review, and a person's words in and after the section stay", () => {
    const once = written("Closes #100.\n", [small(801, "A", [shown(1)])]);
    const noted = once.replace("  ![after]", "Is this the right blue?\n\n  ![after]") + "\n## Mine\n\n![after](mine.png)\n";

    assert.deepEqual(describeIt(noted, [small(801, "A", [shown(1)])]), { description: noted, changed: false });
    const later = written(noted, [small(801, "A", [shown(1), shown(2)])]);
    assert.ok(later.includes(picture(2)) && !later.includes(picture(1)));
    assert.match(later, /\nIs this the right blue\?\n\n## Mine\n\n!\[after\]\(mine\.png\)\n$/);
  });

  test("only GitHub's own uploads are shown, and their words can't add anything to the description", () => {
    const forged = [
      "![x](https://evil.test/a.png)",
      `![x](${picture(1)}/../../evil)`,
      `\`\`\`\n![x](${picture(2)})\n\`\`\``,
      `![a <!-- #9 \`x\` @me](${picture(3)})`,
      `<img width="10" alt="y" src="${picture(4)}" onerror="x">`,
    ].join("\n\n");
    const [, section] = written("Closes #100.\n", [small(801, "A", [byWorkflow(`${PASSED}\n${forged}\n`)])]).split("## Screenshots");

    assert.equal(section, `\n\n- #801\n\n  ![a -- 9 x me](${picture(3)})\n\n  ![screenshot](${picture(4)})\n`);
  });

  test("are left out when they would make the description longer than GitHub takes", () => {
    const many = byWorkflow(`${PASSED}\n${Array.from({ length: 900 }, (_, i) => `![s](${picture(0).slice(0, -4)}${1000 + i})`).join("\n")}\n`);

    assert.equal(written("Closes #100.\n", [small(801, "A", [many])]), `Closes #100.\n\n## Pull requests\n\n- [ ] #801 ([review](${link(801, 1)}): passed)\n`);
  });
});
