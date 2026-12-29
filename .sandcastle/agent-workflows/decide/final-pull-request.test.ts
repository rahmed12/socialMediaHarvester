import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { finalDescription } from "./final-pull-request.ts";

describe("the final pull request's description", () => {
  const merged = [
    { number: 802, title: "Second ticket" },
    { number: 801, title: "First ticket" },
  ];
  const describeIt = (description: string, pullRequests = merged) =>
    finalDescription({ description, merged: pullRequests });

  const OPENED = "Closes #100.\n\nEvery ticket of the spec.\n";
  const FRESH = [
    "Closes #100.",
    "",
    "Every ticket of the spec.",
    "",
    "## Pull requests",
    "",
    "- [ ] #801 First ticket",
    "- [ ] #802 Second ticket",
    "",
  ].join("\n");

  test("keeps what it opened with, and lists every small pull request with a box", () => {
    assert.deepEqual(describeIt(OPENED), { description: FRESH, changed: true });
  });

  test("is left alone when it lists them all", () => {
    assert.deepEqual(describeIt(FRESH), { description: FRESH, changed: false });
  });

  test("gets a later fix's pull request added, every tick and everything a person wrote kept", () => {
    const edited =
      FRESH.replace("- [ ] #801", "- [x] #801").replace("- [ ] #802", "- [X] #802").replaceAll("\n", "\r\n") +
      "\r\nMy note.\r\n";

    assert.deepEqual(describeIt(edited, [...merged, { number: 805, title: "A fix" }]), {
      description: edited.replace("#802 Second ticket\r\n", "#802 Second ticket\r\n- [ ] #805 A fix\n"),
      changed: true,
    });
  });

  test("does not take a longer number, or a mention outside the list, for one listed", () => {
    const { description } = describeIt(`${FRESH}\nSee #80.\n`, [...merged, { number: 80, title: "Early" }]);

    assert.match(description, /^- \[ \] #80 Early$/m);
  });

  test("gets the list back when a person took it out", () => {
    assert.deepEqual(describeIt("Closes #100.").description, "Closes #100.\n\n## Pull requests\n\n- [ ] #801 First ticket\n- [ ] #802 Second ticket\n");
  });
});
