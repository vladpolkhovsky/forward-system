package by.forward.forward_system.config;

import by.forward.forward_system.core.dto.auth.UserDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class JwtRelatedThings {

    private final static TypeReference<Map<String, Object>> mapperTypeReference = new TypeReference<>() {
    };

    private final JwtProperties jwtProperties;
    private final ObjectMapper mapper;

    public void setAuthCookie(HttpServletResponse response, UserDto userDto) {
        ZonedDateTime issuedAt = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        ZonedDateTime expiresAt = issuedAt.plusMonths(6);
        String token = Jwts.builder()
            .subject(userDto.getUsername())
            .claims(mapper.convertValue(userDto, mapperTypeReference))
            .expiration(Date.from(expiresAt.toInstant()))
            .issuedAt(Date.from(issuedAt.toInstant()))
            .signWith(getSignKey())
            .compact();
        writeCookie(response, token, Duration.between(issuedAt, expiresAt));
    }

    public void clearAuthCookie(HttpServletResponse response) {
        writeCookie(response, "", Duration.ZERO);
    }

    private void writeCookie(HttpServletResponse response, String token, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(jwtProperties.getJwtCookieName(), token)
            .httpOnly(true)
            .maxAge(maxAge)
            .sameSite("Lax")
            .path("/")
            .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private SecretKey getSignKey() {
        return Keys.hmacShaKeyFor(jwtProperties.getJwtSigningKey().getBytes(StandardCharsets.UTF_8));
    }

    public UserDto parseJwtToken(String token) {
        Claims payload = Jwts.parser().verifyWith(getSignKey()).build()
            .parseSignedClaims(token).getPayload();
        UserDto user = mapper.convertValue(payload, UserDto.class);
        if (payload.getExpiration() == null || user.getId() == null || user.getUsername() == null
            || user.getUsername().isBlank() || user.getRoles() == null) {
            throw new MalformedJwtException("Missing session data");
        }
        return user;
    }

    @Data
    @Component
    public static class JwtProperties {
        @Value("${jwt.signing.key}")
        private String jwtSigningKey;
        @Value("${jwt.cookie.name}")
        private String jwtCookieName;
    }
}
