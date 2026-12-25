package by.forward.forward_system.core.auth;

import by.forward.forward_system.config.JwtRelatedThings;
import by.forward.forward_system.core.dto.auth.UserDto;
import by.forward.forward_system.core.enums.auth.Authority;
import by.forward.forward_system.core.jpa.model.UserEntity;
import by.forward.forward_system.core.jpa.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class AccountAccessFilter extends OncePerRequestFilter {

    private final UserRepository userRepository;
    private final JwtRelatedThings jwtRelatedThings;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/login") || path.equals("/logout")
            || path.startsWith("/static/") || path.startsWith("/download-file/")) {
            chain.doFilter(request, response);
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof UserDto user)) {
            response.sendRedirect("/login");
            return;
        }

        Optional<UserEntity> account = userRepository.findByUsernameAndDeletedIsFalse(user.getUsername())
            .filter(entity -> user.getId().equals(entity.getId()));
        if (account.isEmpty()) {
            SecurityContextHolder.clearContext();
            jwtRelatedThings.clearAuthCookie(response);
            response.sendRedirect("/login");
            return;
        }

        UserEntity current = account.get();
        user.setRoles(current.getAuthorities().stream().toList());
        if (user.getRoles().contains(Authority.BANNED) && !path.equals("/ban")
            && !path.startsWith("/load-file/") && !path.startsWith("/ai-log/")) {
            response.sendRedirect("/ban");
            return;
        }
        if (!Boolean.TRUE.equals(current.getNewAgreementSigned())
            && !path.equals("/user-agreement") && !path.equals("/ban")) {
            response.sendRedirect("/user-agreement");
            return;
        }

        chain.doFilter(request, response);
    }
}
