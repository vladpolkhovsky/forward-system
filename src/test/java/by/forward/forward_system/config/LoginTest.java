package by.forward.forward_system.config;

import by.forward.forward_system.config.handler.SessionSettingsHandler;
import by.forward.forward_system.core.auth.AccountAccessFilter;
import by.forward.forward_system.core.auth.DatabaseUserDetailsService;
import by.forward.forward_system.core.enums.auth.Authority;
import by.forward.forward_system.core.jpa.model.UserEntity;
import by.forward.forward_system.core.jpa.repository.UserRepository;
import by.forward.forward_system.core.mapper.UserMapperImpl;
import by.forward.forward_system.core.utils.AuthUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {"jwt.cookie.name=TEST_LOGIN", "jwt.signing.key=" + LoginTest.KEY})
@ContextConfiguration(classes = {
    SecurityConfig.class, WebMvcConfiguration.class, SessionSettingsHandler.class,
    JwtAuthenticationFilter.class, JwtRelatedThings.class, JwtRelatedThings.JwtProperties.class,
    DatabaseUserDetailsService.class, AccountAccessFilter.class, UserMapperImpl.class, LoginTest.Pages.class
})
class LoginTest {
    static final String KEY = "test-key-only-for-login-regression-tests";
    private static final SecretKey SIGNING_KEY = Keys.hmacShaKeyFor(KEY.getBytes(StandardCharsets.UTF_8));
    private static final String COOKIE = "TEST_LOGIN";

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    @MockBean UserRepository users;
    private UserEntity author;

    @BeforeEach
    void setUp() {
        author = new UserEntity();
        author.setId(42L);
        author.setUsername("author");
        author.setPassword(encoder.encode("password"));
        author.setRoles("AUTHOR");
        author.setNewAgreementSigned(true);
        when(users.findByUsernameAndDeletedIsFalse("author")).thenReturn(Optional.of(author));
    }

    private static JwtBuilder authorToken() {
        return Jwts.builder().subject("author").claim("id", 42L).claim("username", "author")
            .claim("roles", List.of("AUTHOR"));
    }

    static Stream<String> invalidTokens() {
        return Stream.of("", "invalid",
            authorToken().expiration(Date.from(Instant.now().minusSeconds(60))).signWith(SIGNING_KEY).compact(),
            authorToken().expiration(Date.from(Instant.now().plusSeconds(60))).signWith(Jwts.SIG.HS256.key().build()).compact(),
            authorToken().claim("id", "invalid").signWith(SIGNING_KEY).compact(),
            authorToken().signWith(SIGNING_KEY).compact());
    }

    @ParameterizedTest(name = "invalid cookie #{index}")
    @MethodSource("invalidTokens")
    void invalidCookieIsRemovedWithoutBlockingLogin(String token) throws Exception {
        Cookie stale = new Cookie(COOKIE, token);
        mvc.perform(get("/main").cookie(stale))
            .andExpect(redirectedUrl("http://localhost/login"))
            .andExpect(cookie().maxAge(COOKIE, 0))
            .andExpect(cookie().path(COOKIE, "/"));
        mvc.perform(get("/login").cookie(stale))
            .andExpect(status().isOk())
            .andExpect(view().name("security/login"))
            .andExpect(cookie().maxAge(COOKIE, 0));
    }

    @Test
    void noSessionRequiresLoginWithoutClearingOtherCookies() throws Exception {
        mvc.perform(get("/main").cookie(new Cookie("theme", "dark")))
            .andExpect(redirectedUrl("http://localhost/login"))
            .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void rolesAreRefreshedWithoutAnotherLogin() throws Exception {
        Cookie cookie = login();
        author.addRole(Authority.MANAGER);
        mvc.perform(get("/roles").cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").value(org.hamcrest.Matchers.containsInAnyOrder("AUTHOR", "MANAGER")));
    }

    @Test
    void loginReplacesStaleCookieAndOpensAccount() throws Exception {
        Cookie cookie = login();
        Claims claims = Jwts.parser().verifyWith(SIGNING_KEY).build().parseSignedClaims(cookie.getValue()).getPayload();
        Duration ttl = Duration.between(claims.getIssuedAt().toInstant(), claims.getExpiration().toInstant());
        assertThat(cookie.getMaxAge()).isEqualTo(ttl.toSeconds());
        assertThat(ttl).isBetween(Duration.ofDays(180), Duration.ofDays(185));
        mvc.perform(get("/main").cookie(cookie))
            .andExpect(status().isOk())
            .andExpect(content().string("author"))
            .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void invalidCookieDoesNotBypassPasswordCheckOrBlockLogout() throws Exception {
        Cookie stale = new Cookie(COOKIE, "invalid");
        mvc.perform(post("/login").cookie(stale).param("username", "author").param("password", "wrong"))
            .andExpect(redirectedUrl("/login?error"));
        mvc.perform(get("/logout").cookie(stale))
            .andExpect(redirectedUrl("/login"))
            .andExpect(cookie().maxAge(COOKIE, 0));
    }

    @Test
    void oldSessionDoesNotSurviveUsernameReassignment() throws Exception {
        Cookie cookie = login();
        author.setId(43L);
        mvc.perform(get("/main").cookie(cookie))
            .andExpect(redirectedUrl("/login"))
            .andExpect(cookie().maxAge(COOKIE, 0));
    }

    @Test
    void banTakesPrecedenceOverUnsignedAgreementWithoutRedirectLoop() throws Exception {
        Cookie cookie = login();
        author.setNewAgreementSigned(false);
        mvc.perform(get("/main").cookie(cookie)).andExpect(redirectedUrl("/user-agreement"));
        mvc.perform(get("/user-agreement").cookie(cookie)).andExpect(status().isOk());
        author.addRole(Authority.BANNED);
        mvc.perform(get("/main").cookie(cookie)).andExpect(redirectedUrl("/ban"));
        mvc.perform(get("/ban").cookie(cookie)).andExpect(status().isOk());
    }

    private Cookie login() throws Exception {
        var response = mvc.perform(post("/login").cookie(new Cookie(COOKIE, "invalid"))
                .param("username", "author").param("password", "password"))
            .andExpect(redirectedUrl("/main"))
            .andExpect(cookie().httpOnly(COOKIE, true))
            .andExpect(cookie().path(COOKIE, "/"))
            .andReturn().getResponse();
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).hasSize(1);
        return response.getCookie(COOKIE);
    }

    @RestController
    static class Pages {
        @GetMapping("/roles")
        List<String> roles() {
            return AuthUtils.getCurrentUserDetails().getAuthorities().stream()
                .map(role -> role.getAuthority()).toList();
        }

        @GetMapping({"/main", "/ban", "/user-agreement"})
        String page() {
            return AuthUtils.getCurrentUserDetails().getUsername();
        }
    }
}
