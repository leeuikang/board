---
name: next-step
model: opus
description: Implements the next unchecked step from docs/00-overview.md end to end — read spec, clarify, implement, test, review, update checkboxes, suggest a commit message (the user commits). Use when the user says "다음 단계", "next step", or names a docs step to implement.
---

# Next Step

Work through exactly ONE step from `docs/`. Never start the following step in the same run.

## 1. Pick the step
- Read `docs/00-overview.md`. The target is the first unchecked `- [ ]` item under "진행 순서", unless the user named a specific step.
- Skip items marked `— 보류` (on hold, e.g. 11 waiting for Docker). Tell the user in one line which held steps you skipped and why. Work on a held step only when the user names it, and first check whether its blocker is gone (for 11: `docker --version` works).
- Read that step's doc fully. Also read earlier step docs it depends on (e.g. 02–04 use the exception format from 01).

## 2. Clarify before coding
- List anything the doc leaves open (marked **미정**, "제안", or ambiguous) and ask the user. Do not pick silently.
- State a short plan mapped to the doc's 완료 기준:
  ```
  1. [what] → verify: [which test / criterion]
  ```

## 3. Implement
- Follow the `spring-conventions` skill and the package layout in `00-overview.md`.
- Write tests for every 완료 기준 item and every status code in the doc's table.
- Add dependencies only if the doc says this step adds them (e.g. Security in 04).

## 4. Verify
- Run `./gradlew test` yourself (JAVA_HOME per CLAUDE.md) and read only the result line and failures, e.g. `--console=plain 2>&1 | grep -E "FAILED|tests completed|BUILD"`. Fix failures and rerun until all pass.
- Run the `code-reviewer` agent. Fix real issues; tell the user about any you deliberately skip.

## 5. Close out
- Check off satisfied items in the step doc's "완료 기준" and the step in `00-overview.md`. Leave unmet items unchecked and say why.
- Update docs: record decisions in the step doc, update README (progress, API table, rules), and add `(NN 이후)` notes to earlier step docs whose behavior changed. Lists that many steps extend (endpoints/status codes/🔒, security log events, post-delete cascade, migrations) are updated only in their canonical place from `00-overview.md` "문서 규칙" — never re-list them in the step doc or other docs, link instead. `DocsConsistencyTest` (part of `./gradlew test`) fails if the canonical docs drift from the code. Then run the `doc-sync-checker` agent and fix the gaps it reports.
- Show the user a summary (files changed, tests added, open questions).
- Never run `git commit` — the user commits. Only suggest the files to stage and a commit message following recent history (e.g. `-feat : 01 공통 예외 처리`).
