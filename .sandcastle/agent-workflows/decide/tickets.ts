import { SUB_ISSUE_LIMIT } from "./spec-step.ts";

/** The points the `to-tickets` skill sizes a ticket with. */
export const TICKET_POINTS = [1, 2, 3, 5, 8, 13] as const;

export const TITLE_MAX_LENGTH = 100;

/**
 * What is wrong with the ticket writer's answer, one sentence each: none
 * means the workflow may publish it. Checked in the agent's run, so it can
 * correct its answer, and again in the job that publishes, which no agent
 * shares a runner with.
 */
export function ticketProblems(answer: unknown): string[] {
  if (!isObject(answer)) {
    return ["The ticket writer's answer is not a JSON object."];
  }
  const problems: string[] = [];
  const { tickets, assumptions } = answer;
  if (!Array.isArray(tickets) || tickets.length === 0) {
    problems.push("The ticket writer returned no tickets.");
  } else if (tickets.length > SUB_ISSUE_LIMIT) {
    problems.push(
      `The ticket writer returned ${tickets.length} tickets; the factory reads at most ${SUB_ISSUE_LIMIT}.`,
    );
  }
  (Array.isArray(tickets) ? tickets : []).forEach((ticket: unknown, i) => {
    problems.push(...problemsOfTicket(isObject(ticket) ? ticket : {}, i));
  });
  if (!Array.isArray(assumptions)) {
    problems.push("The ticket writer returned no list of assumptions.");
  } else if (assumptions.some((assumption) => !isText(assumption))) {
    problems.push("An assumption is blank.");
  }
  return problems;
}

function problemsOfTicket(ticket: Record<string, unknown>, i: number): string[] {
  const { title, body, points, blocked_by: blockedBy } = ticket;
  const problems: string[] = [];
  if (!isText(title)) {
    problems.push(`Ticket ${i} has no title.`);
  } else if (title.length > TITLE_MAX_LENGTH) {
    problems.push(`Ticket ${i} has a title longer than ${TITLE_MAX_LENGTH} characters.`);
  }
  if (!isText(body)) {
    problems.push(`Ticket ${i} has no body.`);
  }
  if (!TICKET_POINTS.some((allowed) => allowed === points)) {
    problems.push(`Ticket ${i} has points ${JSON.stringify(points)}, not ${TICKET_POINTS.join(", ")}.`);
  }
  if (!Array.isArray(blockedBy)) {
    problems.push(`Ticket ${i} has no blocked_by list.`);
  } else {
    // Blockers come first, so each one exists by the time its link is made.
    blockedBy
      .filter((blocker) => !(Number.isInteger(blocker) && blocker >= 0 && blocker < i))
      .forEach((blocker) =>
        problems.push(`Ticket ${i} is blocked by ${JSON.stringify(blocker)}, which is not an earlier ticket.`),
      );
  }
  return problems;
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isText(value: unknown): value is string {
  return typeof value === "string" && /\S/.test(value);
}
