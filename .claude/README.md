# .claude 구성

이 프로젝트에서 Claude Code가 쓰는 서브에이전트와 스킬을 정리합니다.

## 디렉토리 구조

```
.claude/
├── README.md                      이 문서
├── agents/
│   ├── code-reviewer.md           변경 사항 리뷰
│   └── test-runner.md             Gradle 테스트 실행
└── skills/
    ├── karpathy-guidelines/
    │   └── SKILL.md               LLM 코딩 실수 방지 지침
    ├── next-step/
    │   └── SKILL.md               docs 단계 하나를 끝까지 진행
    └── spring-conventions/
        └── SKILL.md               이 프로젝트의 Spring 코드 규칙
```

## 작업 흐름

`/next-step` 하나로 시작하고, 나머지는 그 안에서 호출됩니다.

```
/next-step
 ├─ 1. docs/00-overview.md에서 체크 안 된 첫 단계 선택 → 해당 docs 문서 읽기
 ├─ 2. 미정·애매한 항목 질문, 완료 기준에 맞춘 계획 제시
 ├─ 3. 구현 ──────────── spring-conventions, karpathy-guidelines 참고
 ├─ 4. 검증
 │    ├─ ./gradlew test ─ 직접 실행, 전체 통과할 때까지 수정 후 재실행
 │    └─ code-reviewer ─ spring-conventions 위반 + 완료 기준 충족 여부 확인
 └─ 5. 체크박스 갱신 → 요약 보고 → 커밋 메시지 제안 (커밋은 사용자가 직접)
```

## 서브에이전트

| 이름 | 모델 | 도구 | 역할 |
| --- | --- | --- | --- |
| `test-runner` | haiku | Bash, Read, Grep, Glob | `./gradlew test` 실행 후 통과·실패 수와 실패 원인을 짧게 보고합니다. JDK·`JAVA_HOME` 문제는 테스트 실패와 구분해 "환경 문제"로 보고합니다. |
| `code-reviewer` | sonnet | Read, Grep, Glob, Bash | `git diff`를 CLAUDE.md 지침과 `spring-conventions` 기준으로 검토하고, 해당 단계 docs의 완료 기준·엔드포인트별 충족 여부를 보고합니다. |

두 에이전트 모두 파일을 수정하지 않고 보고만 합니다.

## 스킬

| 이름 | 언제 쓰나 | 내용 |
| --- | --- | --- |
| `next-step` | "다음 단계", `/next-step`, 특정 단계(01–04) 구현 요청 | 단계 선택부터 커밋 메시지 제안까지 한 단계만 진행하는 절차. sonnet으로 실행 |
| `spring-conventions` | `src/` 코드 작성·리뷰 시 | 계층별 역할, 생성자 주입, record DTO, `@Transactional`, 공통 예외 사용, 테스트 패턴, Spring Boot 4 주의점 |
| `karpathy-guidelines` | 코드 작성·리뷰·리팩터링 시 | 가정 명시, 최소 구현, 국소적 변경, 검증 가능한 목표 |

## 관련 문서

- `CLAUDE.md` — 빌드 명령과 코딩 지침
- `docs/00-overview.md` — 구현 순서와 진행 체크리스트
