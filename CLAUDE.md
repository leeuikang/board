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