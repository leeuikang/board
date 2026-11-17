---
name: spring-conventions
description: Code conventions for this board project (Spring Boot 4.1, Java 17, JPA, H2) — layering, DTOs, transactions, exception usage, test patterns, and Spring Boot 4 pitfalls. Use when writing or reviewing code under src/.
---

# Spring Conventions

Keep every domain (`post`, `comment`, `member`) shaped the same way. When in doubt, copy the pattern of the domain already implemented.

## Layers
- **controller**: request mapping, `@Valid`, status codes only. No business logic, no repository calls.
- **service**: business logic. Class-level `@Transactional(readOnly = true)`; write methods add `@Transactional`.
- **repository**: `JpaRepository` interfaces. Add query methods only when a service needs them.
- **domain**: JPA entities. protected no-arg constructor for JPA, no public setters — change state through intent-named methods (e.g. `update(title, content)`).
- **dto**: request/response types as Java `record`s. Never return entities from controllers. Validation annotations (`@NotBlank`, `@Size`) live on request DTOs. String fields stored in a length-limited column also get a `@Size(max = <column length>)`, so an over-long value is a 400 instead of a DB error.

## Concurrency (see docs/00-overview.md "동시 요청 처리")
- Any write to a post or to data hanging off a post (comments, likes, and future ones) first locks the post with `postRepository.findByIdForUpdate(...)`. Reads never lock.
- Child rows of a post use `@OnDelete(action = OnDeleteAction.CASCADE)` on their `post` FK instead of bulk-deleting in the service.
- Don't catch `DataIntegrityViolationException` inside a `@Transactional` method to continue: the transaction is already rollback-only. Prevent the race with the lock instead.
- Add a concurrent integration test (threads + `CountDownLatch`) for new write paths that can race with post deletion. Assert both the responses (never 500) and the final DB state.

## Injection
- Constructor injection with `final` fields only. No field `@Autowired`.
- No Lombok unless it is added to `build.gradle` first (it currently is not).

## Errors
- Use the exceptions and `{ "status": ..., "message": ... }` response defined in step 01 (`global/exception`). Don't create per-domain error formats.
- Missing resource → throw the shared not-found exception from the service, not `Optional` handling in the controller.

## Tests
- Controller: `@WebMvcTest(XxxController.class)` + `MockMvc`, service mocked with `@MockitoBean`. Assert status code and JSON fields.
- Repository: `@DataJpaTest` for custom queries and cascades (e.g. comments and likes deleted with post).
- Cover each status code listed in the step doc (201/200/204/400/404/…).

## Spring Boot 4 pitfalls
- Starters are modular: `spring-boot-starter-webmvc`, test starters `spring-boot-starter-webmvc-test` / `spring-boot-starter-data-jpa-test`.
- Test slice annotations moved packages (e.g. `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`, `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`). `@MockBean` is gone — use `@MockitoBean`.
- Jackson 3 is default: `ObjectMapper` etc. are under `tools.jackson.*`; annotations stay `com.fasterxml.jackson.annotation.*`.
- Security (step 04) is Spring Security 7: lambda DSL only, `SecurityFilterChain` bean, no `WebSecurityConfigurerAdapter`.
- If an import doesn't resolve, check the actual jar via the compile error rather than guessing Boot 3 package names.
