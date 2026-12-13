# Per-Handle Collection Schedules at UTC clock times, staggered by expected cost

Each Handle has its own Collection Schedule: one or more UTC clock times plus a day rule. We chose this over one cadence per Platform, over intervals ("every 6 hours"), and over cron expressions, because the people who set them think in clock times ("every day at 9am") and because the Rate Limits we live under punish everyone starting at once. Cron makes it trivial to pile hundreds of Handles onto `0 0 * * *`.

To keep the load spread, each Platform's day is cut into slots, each owning an even share of the Platform's budget. New Handles go to the least busy slot; an edited time moves forward to the first slot where the Handle's Expected Cost fits. Slots are filled by expected cost, not by counting Handles, since one @NBA-sized Handle can cost as much as ten small ones. There is no "pin exact time" override.

Filling slots ignores day rules: every booked time counts in its slot as if it ran every day. We chose this over weighting each booking by how often its day rule runs, which would mean a slot's load differs by day and a time placed on a quiet Monday could crowd a busy Tuesday. The cost is that weekly and monthly Handles over-fill slots, so the plan spreads runs out more than it needs to and leaves part of the budget unused on most days. That errs on the safe side of the Rate Limit; if slots start running out, weight bookings by their day rule instead.

On the Meta Platforms, entered times are deliberately not moved yet. The app doesn't count Meta's Rate Limit in units, only reads the share Meta reports, so it has no expected cost to fit into a slot; runs pause instead when the reported share gets high. We'll stagger them once Meta's Rate Limit is hit in practice (decided 2026-12-05).

Schedules are anchored to the clock, so late runs don't drift later ones, and runs missed while the app was down are skipped: the next run rescans the full Tracking Window (ADR 0001). See [the decision](https://github.com/rahmed12/socialMediaHarvester/issues/11).
