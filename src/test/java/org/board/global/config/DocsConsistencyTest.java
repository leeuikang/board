package org.board.global.config;

import org.board.audit.domain.AdminAuditAction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 문서와 코드가 어긋나지 않는지 기계적으로 확인한다(docs/00의 "문서 규칙").
 * 여러 단계가 함께 늘리는 목록은 기준 문서 한 곳에만 두고, 그 기준 문서를 여기서 코드와 맞춘다.
 * 실패하면 코드가 아니라 문서를 고칠 일이 대부분이다.
 */
@SpringBootTest
class DocsConsistencyTest {

    /** README 표에는 있지만 이 테스트의 기본(세션) 모드에서 컨트롤러로 등록되지 않는 요청. */
    private static final Set<String> README_ONLY = Set.of(
            "POST /api/auth/logout",   // Security 필터가 처리한다
            "POST /api/auth/refresh",  // JWT 모드에서만 등록된다
            "GET /api/auth/oauth2/{provider}/callback", // Security 필터가 처리한다
            "GET /actuator/health");   // actuator

    /** 공개 경로 설정(PUBLIC_ENDPOINTS)에 없지만 로그인 없이 되는 요청. 로그아웃은 로그인 검사보다 먼저 처리된다. */
    private static final Set<String> UNLOCKED_OUTSIDE_PUBLIC_ENDPOINTS = Set.of("POST /api/auth/logout");

    /** 지난 단계 기록으로 남긴 옛 메시지. 뒤 단계의 "(NN 이후)" 메모로 지금 메시지를 함께 적었다. */
    private static final Set<String> HISTORICAL_MESSAGES = Set.of(
            "sort: latest, likes, views 중 하나여야 합니다."); // 14, (16 이후) comments가 더해짐

    /** 문서에만 있는 설정 키. 고르지 않은 선택지로 적힌 것이다. */
    private static final Set<String> UNUSED_PROPERTY_KEYS = Set.of("board.admin.emails"); // 13의 (나)

    private static final Pattern README_API_ROW =
            Pattern.compile("^\\|([^|]+)\\|\\s*((?:GET|POST|PUT|PATCH|DELETE)[^|]*)\\|\\s*(/[^|\\s]*)\\s*\\|");
    private static final Pattern QUOTED = Pattern.compile("`([^`]+)`");
    private static final Pattern MESSAGE = Pattern.compile(".*[가-힣].*(니다|세요)\\..*");
    private static final Pattern PROPERTY_KEY = Pattern.compile("board\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)+");

    private static String readme;
    private static List<Path> docs;
    private static String mainSource;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @BeforeAll
    static void readFiles() throws IOException {
        readme = Files.readString(Path.of("README.md"));
        try (Stream<Path> files = Files.list(Path.of("docs"))) {
            docs = files.filter(p -> p.toString().endsWith(".md")).sorted().toList();
        }
        try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
            StringBuilder all = new StringBuilder();
            for (Path p : files.filter(Files::isRegularFile).toList()) {
                all.append(Files.readString(p)).append('\n');
            }
            mainSource = all.toString();
        }
    }

    private record ApiRow(String method, String path, boolean locked) {

        String key() {
            return method + " " + path;
        }
    }

    private static List<ApiRow> readmeApiRows() {
        List<ApiRow> rows = new ArrayList<>();
        for (String line : readme.lines().toList()) {
            Matcher m = README_API_ROW.matcher(line);
            if (!m.find()) {
                continue;
            }
            boolean locked = m.group(1).contains("🔒");
            String path = m.group(3).replaceAll("\\?.*", "");
            for (String method : m.group(2).trim().split("·")) {
                rows.add(new ApiRow(method.trim(), path, locked));
            }
        }
        return rows;
    }

    /** 경로 변수 이름은 문서와 코드가 달라도 된다({id}와 {postId}). */
    private static String normalize(String key) {
        return key.replaceAll("\\{[^}]+}", "{}");
    }

    @Test
    void README_API_표와_컨트롤러의_요청이_같다() {
        Set<String> documented = readmeApiRows().stream().map(r -> normalize(r.key()))
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> mapped = new TreeSet<>();
        handlerMapping.getHandlerMethods().keySet().forEach(info -> info.getMethodsCondition().getMethods()
                .forEach(method -> info.getPatternValues().stream().filter(p -> p.startsWith("/api/"))
                        .forEach(p -> mapped.add(normalize(method.name() + " " + p)))));

        Set<String> missingInReadme = new TreeSet<>(mapped);
        missingInReadme.removeAll(documented);
        Set<String> missingInCode = new TreeSet<>(documented);
        missingInCode.removeAll(mapped);
        README_ONLY.forEach(k -> missingInCode.remove(normalize(k)));

        assertThat(missingInReadme).as("컨트롤러에는 있고 README API 표에는 없는 요청").isEmpty();
        assertThat(missingInCode).as("README API 표에는 있고 컨트롤러에는 없는 요청").isEmpty();
    }

    @Test
    void README의_자물쇠_표시가_공개_경로_설정과_같다() {
        List<String> wrong = new ArrayList<>();
        for (ApiRow row : readmeApiRows()) {
            MockHttpServletRequest request =
                    new MockHttpServletRequest(row.method(), row.path().replaceAll("\\{[^}]+}", "1"));
            boolean publicEndpoint = SecurityConfig.PUBLIC_ENDPOINTS.matches(request)
                    || UNLOCKED_OUTSIDE_PUBLIC_ENDPOINTS.contains(row.key());
            if (row.locked() == publicEndpoint) {
                wrong.add(row.key() + (row.locked() ? " (README는 🔒, 코드는 공개)" : " (README는 공개, 코드는 로그인 필요)"));
            }
        }
        assertThat(wrong).as("README의 🔒 표시가 SecurityConfig.PUBLIC_ENDPOINTS와 다른 요청").isEmpty();
    }

    @Test
    void 문서에_인용한_오류_메시지가_코드에_있다() throws IOException {
        List<String> missing = new ArrayList<>();
        for (Path file : allDocs()) {
            for (String line : Files.readAllLines(file)) { // 줄 단위: 코드 블록의 ```가 짝을 흐트러뜨리지 않게
                Matcher m = QUOTED.matcher(line);
                while (m.find()) {
                    String quoted = m.group(1);
                    if (!MESSAGE.matcher(quoted).matches() || HISTORICAL_MESSAGES.contains(quoted)) {
                        continue;
                    }
                    String core = quoted
                            .replaceFirst("^[a-zA-Z]+: ", "")          // 검증 메시지의 "필드: " 접두사
                            .replaceFirst(" ?\\.\\.\\.$", "")           // "...": 뒷부분 생략
                            .replaceFirst(" \\([^)]*(까지|영구 정지)\\)$", ""); // 정지 끝 시각
                    if (!mainSource.contains(core)) {
                        missing.add(file + ": " + quoted);
                    }
                }
            }
        }
        assertThat(missing).as("문서에 인용했지만 코드에 없는 메시지").isEmpty();
    }

    @Test
    void 문서에_적은_설정_키가_코드에_있다() throws IOException {
        Set<String> missing = new TreeSet<>();
        for (Path file : allDocs()) {
            Matcher m = PROPERTY_KEY.matcher(Files.readString(file));
            while (m.find()) {
                String key = m.group();
                if (!UNUSED_PROPERTY_KEYS.contains(key) && !mainSource.contains(key)) {
                    missing.add(file + ": " + key);
                }
            }
        }
        assertThat(missing).as("문서에 적었지만 코드·설정에 없는 키").isEmpty();
    }

    @Test
    void 보안_로그의_모든_이벤트가_12의_이벤트_목록에_있다() throws IOException {
        String logger = Files.readString(Path.of("src/main/java/org/board/member/service/SecurityEventLogger.java"));
        String doc12 = Files.readString(Path.of("docs/12-production-security.md"));
        String eventSection = doc12.substring(doc12.indexOf("#### 보안 이벤트 목록"));

        Set<String> missing = new TreeSet<>();
        Matcher m = Pattern.compile("event=([A-Z_]+)").matcher(logger);
        while (m.find()) {
            if (!eventSection.contains("`" + m.group(1) + "`")) {
                missing.add(m.group(1));
            }
        }
        assertThat(missing).as("docs/12의 보안 이벤트 목록에 없는 이벤트").isEmpty();
    }

    @Test
    void 관리자_작업_기록의_action이_40의_남기는_작업_표와_같다() throws IOException {
        String doc40 = Files.readString(Path.of("docs/40-admin-audit-log.md"));
        String section = doc40.substring(doc40.indexOf("## 남기는 작업"));
        section = section.substring(0, section.indexOf("\n## ", 1));
        Set<String> documented = new TreeSet<>();
        for (String line : section.lines().filter(l -> l.startsWith("| `")).toList()) {
            Matcher m = Pattern.compile("`([A-Z_]+)`").matcher(line.split("\\|")[1]);
            while (m.find()) {
                documented.add(m.group(1));
            }
        }
        Set<String> actions = Stream.of(AdminAuditAction.values()).map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(documented).as("docs/40의 남기는 작업 표").isEqualTo(actions);
    }

    @Test
    void 글_댓글을_연쇄_삭제로_가리키는_테이블이_모두_00의_연쇄_삭제에_있다() throws IOException {
        Set<String> cascading = new TreeSet<>();
        Pattern table = Pattern.compile("(?:create|alter) table (\\w+)");
        try (Stream<Path> files = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path file : files.sorted().toList()) {
                String currentTable = null;
                for (String line : Files.readAllLines(file)) {
                    Matcher t = table.matcher(line);
                    if (t.find()) {
                        currentTable = t.group(1);
                    }
                    if (line.matches(".*references (post|comment) \\(id\\) on delete cascade.*")) {
                        cascading.add(currentTable);
                    }
                }
            }
        }
        String cascadeRule = Files.readString(Path.of("docs/00-overview.md")).lines()
                .filter(l -> l.startsWith("- **연쇄 삭제")).findFirst().orElseThrow();

        assertThat(cascading).isNotEmpty();
        assertThat(cascading.stream().filter(t -> !cascadeRule.contains("`" + t + "`")).toList())
                .as("docs/00의 연쇄 삭제에 없는 테이블").isEmpty();
    }

    private static List<Path> allDocs() {
        List<Path> all = new ArrayList<>(docs);
        all.add(Path.of("README.md"));
        return all;
    }
}
