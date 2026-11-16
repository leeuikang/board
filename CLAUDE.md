# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project state

Freshly generated Spring Initializr project (`board`). Only the bootstrap class `org.board.BoardApplication` and a `contextLoads` smoke test exist so far — no web layer, persistence, or domain code yet. When adding features, new starters (e.g. `spring-boot-starter-web`, `spring-boot-starter-data-jpa`) must be added to `build.gradle`; currently only the bare `spring-boot-starter` is present, so the app starts and exits without serving HTTP.

## Stack

- Java 17 (Gradle toolchain), Spring Boot 4.1.x, Gradle 9.x via wrapper
- Tests: JUnit 5 (JUnit Platform) with `spring-boot-starter-test`
- Base package: `org.board` — keep new components under it so `@SpringBootApplication` component scanning picks them up
- Config: `src/main/resources/application.properties`

## Commands

Use the wrapper (`.\gradlew` on Windows PowerShell, `./gradlew` in bash).

```
./gradlew build                 # compile + test + package
./gradlew bootRun               # run the application
./gradlew test                  # run all tests
./gradlew test --tests "org.board.BoardApplicationTests"                 # single test class
./gradlew test --tests "org.board.BoardApplicationTests.contextLoads"    # single test method
./gradlew clean
```

## Coding Guidelines

Behavioral guidelines to reduce common LLM coding mistakes. Merge with project-specific instructions as needed.

**Tradeoff:** These guidelines bias toward caution over speed. For trivial tasks, use judgment.

## 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

## 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

## 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

## 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.