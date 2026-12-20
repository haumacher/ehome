---
name: ehome-spec-round
description: E-Home's part of a specification round for E-Home and its HomeControl controller; the general method is the personal skill spec-round, loaded first. This skill adds, under the same section numbers, where the evidence lives in both code bases, how tickets split between the two repositories, the records a round keeps (TL tickets, doc/tl-todo.md, doc/ideas.md) and the standing constraints. Use when the user asks for a "specification round", wants to "only discuss features and file tickets", or asks to keep an implementing agent going.
---

# Specification round for E-Home

The method of a round — the loop per proposal, consensus before filing, the ticket body,
supervising an implementing agent — is the personal skill `spec-round`
(`~/.claude/skills/spec-round/`). **Load `spec-round` first.** This skill is E-Home's part of it,
under the same section numbers. Read the skill `ehome-workflow` for the product context: E-Home
(`haumacher/ehome`, `~/devel/ehome`) and the HomeControl firmware (`haumacher/homecontrol`,
`~/devel/homecontrol`) are **one product**, and every proposal is considered on both sides.

The records a round keeps: an engine gap found on the way gets its TL ticket (abstract, in the
engine's terms, without E-Home's example or any reference to E-Home: `ehome-workflow` §8) and its
`doc/tl-todo.md` entry, committed and pushed like any record (the user: "you may change to fill
the records - just no impl").

## 1. The loop per proposal

- **Where the evidence is**, in both repositories: the specs (`homecontrol/spec/*.md`: `api.md`,
  `runtime-image.md`, `rules.md`, `schedules.md`, ...), the firmware headers and limits
  (`core/include/hc/*.h`, `partitions-*.csv`), the web UI (`web/ui/dist/`), and on the E-Home side
  the model (`WEB-INF/model/*.model.xml`), the image writer (`RuntimeImage.java`), the views and
  the docs (`doc/`).
- **"It already exists"** (the device page's firmware upload, the command "Vorschlag
  zurückholen"): show where and ask what is missing. The user: "If I request "A" and you thing "A"
  already exist and instead file "B" I become angry."
- **What the user may have forgotten** here: limits of the firmware, migration of existing data,
  the older firmware, access rights, i18n, the simulation, the test corpus.
- **Concrete examples** come from `ehome/samples/KNX-Testsystem.knxproj`: a table of real objects
  and group addresses for a term such as "actuator channel" or "bundling" (the user: "???? what is
  this? Example!").
- **Structure over heuristics**: the user's design of #98 (candidates per device, linked by their
  sending group addresses) instead of rules on names and flags.
- **Put off, not filed**: `doc/ideas.md` of ehome is the master list of open points for both
  repositories ("erst mal so lassen"); commit and push it like any record.

## 2. Tickets

- **One ticket per repository side**, cross-referenced (`haumacher/homecontrol#54` ↔
  `haumacher/ehome#72`): the firmware ticket owns the format/API/spec change, the E-Home ticket
  owns the model, the editor and the image writer.
- *Design* names what an older firmware does under the versioning rules I4/I5 of
  `spec/runtime-image.md`; *Acceptance* names host/unit tests, the shared corpus run on both sides
  (C++ and the Java simulation), a check on the board, a browser check. The spec documents use the
  same style for rejected alternatives.
- The report after filing says what the ticket does (the user: "what did you file then???").
- Labels: `enhancement`, `bug`, `question`, `documentation`, and in homecontrol e.g. `decision`.
- The user's own house (`~/incoming/...`, openHAB configurations, the `.knxproj` in memory) is
  evidence of a need, never the specification (the user: "We are not building an app for my home.
  We are building a product.").

## 3. Supervising the implementing agent

The implementing session is another Claude session on this machine (e.g. `ehome-11`), addressed
as `uds:/tmp/cc-socks/<pid>.sock`; its transcript is
`~/.claude/projects/-home-haui-devel-ehome/<session-id>.jsonl`. A versioning question is answered
from I4/I5, not from intuition. When it reports its queues empty, check `gh issue list` on both
repositories.

## 4. Standing constraints

Never delete outside the scratchpad; the user's home project file is for analysis only (unzip it
into the scratchpad, never commit it, never program it); KNX hardware only via the test router.
