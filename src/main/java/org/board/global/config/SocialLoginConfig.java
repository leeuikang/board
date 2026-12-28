package org.board.global.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.board.member.controller.SocialAccountController;
import org.board.member.controller.SocialLoginResultHandler;
import org.board.member.domain.SocialProvider;
import org.board.member.service.SocialAccountService;
import org.board.member.service.SocialLinkStart;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.WebUtils;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 소셜 로그인(docs/56). 리다이렉트, {@code state}·{@code nonce}·PKCE, 코드 교환, ID 토큰 검증은 Spring Security가 하고
 * 그 뒤는 {@link SocialLoginResultHandler}가 한다. 세션·JWT 모드에 똑같이 적용된다.
 */
@Configuration
public class SocialLoginConfig {

    private static final String START_PATH = "/api/auth/oauth2";
    private static final String CALLBACK = "{baseUrl}/api/auth/oauth2/{registrationId}/callback";
    /** 제공자가 느려도 요청 스레드를 오래 잡지 않게 한다. */
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    /** 클라이언트 id가 있는 제공자만 켠다. 하나도 없어도 앱은 시작되고, 그 제공자는 404다. */
    @Bean
    ClientRegistrationRepository clientRegistrationRepository(
            @Value("${board.social-login.google.client-id}") String googleId,
            @Value("${board.social-login.google.client-secret}") String googleSecret,
            @Value("${board.social-login.kakao.client-id}") String kakaoId,
            @Value("${board.social-login.kakao.client-secret}") String kakaoSecret) {
        Map<String, ClientRegistration> registrations = new HashMap<>();
        if (!googleId.isBlank()) {
            registrations.put(SocialProvider.GOOGLE.id(), google(googleId, googleSecret));
        }
        if (!kakaoId.isBlank()) {
            registrations.put(SocialProvider.KAKAO.id(), kakao(kakaoId, kakaoSecret));
        }
        return registrations::get;
    }

    /** https://accounts.google.com/.well-known/openid-configuration */
    static ClientRegistration google(String clientId, String clientSecret) {
        return registration(SocialProvider.GOOGLE, clientId, clientSecret)
                .scope("openid", "email")
                .issuerUri("https://accounts.google.com")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .jwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
                .build();
    }

    /** https://kauth.kakao.com/.well-known/openid-configuration. 이메일의 동의항목은 account_email이다. */
    static ClientRegistration kakao(String clientId, String clientSecret) {
        return registration(SocialProvider.KAKAO, clientId, clientSecret)
                .scope("openid", "account_email")
                .issuerUri("https://kauth.kakao.com")
                .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                .tokenUri("https://kauth.kakao.com/oauth/token")
                .jwkSetUri("https://kauth.kakao.com/.well-known/jwks.json")
                .build();
    }

    /** 필요한 값은 모두 ID 토큰에 있어 회원 정보 주소(userInfoUri)는 부르지 않는다. PKCE는 기본으로 켜져 있다. */
    private static ClientRegistration.Builder registration(SocialProvider provider, String clientId,
                                                           String clientSecret) {
        return ClientRegistration.withRegistrationId(provider.id())
                .clientId(clientId)
                .clientSecret(clientSecret)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST) // 카카오는 이 방식만 받는다
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(CALLBACK);
    }

    @Bean
    SocialLoginConfigurer socialLogin(ClientRegistrationRepository registrations,
                                      SocialAccountService socialAccountService,
                                      SocialLoginResultHandler resultHandler) {
        return http -> http.oauth2Login(login -> login
                .clientRegistrationRepository(registrations)
                .authorizedClientRepository(new DiscardingAuthorizedClientRepository())
                .withObjectPostProcessor(new ObjectPostProcessor<OAuth2LoginAuthenticationFilter>() {
                    // 제공자의 인증을 우리 로그인으로 세션에 저장하지 않는다. 로그인 상태는 회원을 찾은 뒤 LoginHandler가 만든다.
                    // securityContextRepository(...) 설정은 공통 저장소(세션)로 덮어써져서 만들어진 필터에 직접 넣는다
                    @Override
                    public <O extends OAuth2LoginAuthenticationFilter> O postProcess(O filter) {
                        filter.setSecurityContextRepository(new RequestAttributeSecurityContextRepository());
                        return filter;
                    }
                })
                .authorizationEndpoint(e -> e
                        .authorizationRequestResolver(new StartResolver(registrations, socialAccountService))
                        .authorizationRequestRepository(new SessionAuthorizationRequestRepository()))
                .tokenEndpoint(e -> e.accessTokenResponseClient(tokenClient()))
                .redirectionEndpoint(e -> e.baseUri(START_PATH + "/*/callback"))
                .successHandler(resultHandler)
                .failureHandler(resultHandler));
    }

    private static RestClientAuthorizationCodeTokenResponseClient tokenClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(TIMEOUT);
        requestFactory.setReadTimeout(TIMEOUT);
        RestClientAuthorizationCodeTokenResponseClient client = new RestClientAuthorizationCodeTokenResponseClient();
        client.setRestClient(RestClient.builder()
                .requestFactory(requestFactory)
                .configureMessageConverters(converters -> converters.registerDefaults()
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build());
        return client;
    }

    /**
     * 시작 주소(GET)만 제공자로 보낸다. 모르거나 설정하지 않은 제공자와 쓸 수 없는 연결 주소는 null을 돌려주어
     * {@code SocialLoginController}가 응답하게 한다. 연결 주소면 토큰을 사용 처리하고 회원을 인가 요청에 적어 둔다.
     */
    private static final class StartResolver implements OAuth2AuthorizationRequestResolver {

        private static final RequestMatcher START =
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, START_PATH + "/{provider}");

        private final ClientRegistrationRepository registrations;
        private final SocialAccountService socialAccountService;
        private final OAuth2AuthorizationRequestResolver delegate;

        private StartResolver(ClientRegistrationRepository registrations, SocialAccountService socialAccountService) {
            this.registrations = registrations;
            this.socialAccountService = socialAccountService;
            this.delegate = new DefaultOAuth2AuthorizationRequestResolver(registrations, START_PATH);
        }

        @Override
        public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
            RequestMatcher.MatchResult match = START.matcher(request);
            if (!match.isMatch()) {
                return null;
            }
            String provider = match.getVariables().get("provider");
            if (registrations.findByRegistrationId(provider) == null) {
                return null;
            }
            String token = request.getParameter("link");
            if (token == null) {
                return delegate.resolve(request, provider);
            }
            Cookie cookie = WebUtils.getCookie(request, SocialAccountController.LINK_COOKIE);
            Optional<SocialLinkStart> start = cookie == null ? Optional.empty()
                    : socialAccountService.startLink(token, cookie.getValue());
            return start.map(s -> OAuth2AuthorizationRequest.from(delegate.resolve(request, provider))
                    .attributes(attributes -> attributes.put(SocialLoginResultHandler.LINK_START, s))
                    .build()).orElse(null);
        }

        /** 다른 필터가 인가를 요구할 때 쓰는 경로인데, 로그인에만 쓰므로 없다. */
        @Override
        public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String registrationId) {
            return null;
        }
    }

    /** 세션에 둔 인가 요청을 콜백에서 꺼낼 때, 연결을 시작한 회원을 결과 처리기가 볼 수 있게 요청에 옮긴다. */
    private static final class SessionAuthorizationRequestRepository
            implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

        private final HttpSessionOAuth2AuthorizationRequestRepository delegate =
                new HttpSessionOAuth2AuthorizationRequestRepository();

        @Override
        public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
            return delegate.loadAuthorizationRequest(request);
        }

        @Override
        public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                             HttpServletRequest request, HttpServletResponse response) {
            delegate.saveAuthorizationRequest(authorizationRequest, request, response);
        }

        @Override
        public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                     HttpServletResponse response) {
            OAuth2AuthorizationRequest removed = delegate.removeAuthorizationRequest(request, response);
            if (removed != null) {
                request.setAttribute(SocialLoginResultHandler.LINK_START,
                        removed.getAttributes().get(SocialLoginResultHandler.LINK_START));
            }
            return removed;
        }
    }

    /** 제공자의 액세스·리프레시 토큰은 로그인 뒤에 쓰지 않으므로 버린다. 기본 구현은 메모리에 계속 쌓아 둔다. */
    private static final class DiscardingAuthorizedClientRepository implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String clientRegistrationId,
                                                                         Authentication principal,
                                                                         HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient authorizedClient, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {
        }

        @Override
        public void removeAuthorizedClient(String clientRegistrationId, Authentication principal,
                                           HttpServletRequest request, HttpServletResponse response) {
        }
    }
}
