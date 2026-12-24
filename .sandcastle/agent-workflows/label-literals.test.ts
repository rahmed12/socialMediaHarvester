import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import ts from "typescript";

const here = fileURLToPath(new URL(".", import.meta.url));
const labelScript = readFileSync(new URL("../../scripts/create-github-labels", import.meta.url), "utf8");

/** Every label with a "-" or ":" in its name: "bug" is a plain word too. */
const LABELS = [...labelScript.matchAll(/^label ([\w-]*[-:][\w:-]*) /gm)].map(([, name]) => name);

/** Explore's answer, which agent-explore.yml reads: renaming the label must not rename it. */
const NOT_THE_LABEL = new Set(["explore/plan-schema.ts: needs-a-human"]);

interface TypedLabel {
  label: string;
  line: number;
  /** Whether it is all of a constant's value: `const PARKED = "needs-a-human"`. */
  defines: boolean;
}

/** The labels typed in a file's strings and templates; its comments are free to name them. */
function typedLabels(source: string): TypedLabel[] {
  const file = ts.createSourceFile("source.ts", source, ts.ScriptTarget.Latest, true);
  const found: TypedLabel[] = [];
  const visit = (node: ts.Node): void => {
    if (ts.isStringLiteralLike(node) || ts.isTemplateHead(node) || ts.isTemplateMiddleOrTemplateTail(node)) {
      const names = node.text.match(/[\w:-]+/g) ?? [];
      for (const label of names.filter((name) => LABELS.includes(name))) {
        found.push({
          label,
          line: file.getLineAndCharacterOfPosition(node.getStart()).line + 1,
          defines: ts.isVariableDeclaration(node.parent) && node.text === label,
        });
      }
    }
    ts.forEachChild(node, visit);
  };
  visit(file);
  return found;
}

/** Where a label is typed other than in the one constant that defines it. */
function copies(sources: Record<string, string>): string[] {
  const defined = new Set<string>();
  return Object.entries(sources).flatMap(([file, source]) =>
    typedLabels(source).flatMap(({ label, line, defines }) => {
      if (NOT_THE_LABEL.has(`${file}: ${label}`)) return [];
      if (defines && !defined.has(label)) {
        defined.add(label);
        return [];
      }
      return [`${file}:${line} types "${label}"; use the constant that defines it`];
    }),
  );
}

describe("a label is typed once, in the constant that defines it", () => {
  test("in the factory's code; the tests write out the labels they expect", () => {
    const files = readdirSync(here, { recursive: true, encoding: "utf8" })
      .filter((file) => file.endsWith(".ts") && !file.endsWith(".test.ts"))
      .sort();
    const sources = Object.fromEntries(files.map((file) => [file, readFileSync(here + file, "utf8")]));

    assert.deepEqual(copies(sources), []);
  });

  test("a copy is found in a string, a message, a template and a second constant", () => {
    const copy = (line: number, label: string) => `b.ts:${line} types "${label}"; use the constant that defines it`;

    assert.deepEqual(
      copies({
        "a.ts": 'export const PARKED = "needs-a-human";\nexport const IMPLEMENT = "agent:implement";',
        "b.ts": [
          'const parked = labels.includes("needs-a-human");',
          'const todo = "Take `needs-a-human` off.";',
          "const reason = `#${number} carries agent:implement, not ${other}`;",
          'const AGAIN = "needs-a-human";',
        ].join("\n"),
      }),
      [copy(1, "needs-a-human"), copy(2, "needs-a-human"), copy(3, "agent:implement"), copy(4, "needs-a-human")],
    );
  });

  test("a comment, a longer name and the constant itself are no copies", () => {
    assert.deepEqual(
      copies({ "a.ts": '// needs-a-human\nconst PARKED = "needs-a-human";\nconst other = "agent:implement-later";' }),
      [],
    );
  });
});
