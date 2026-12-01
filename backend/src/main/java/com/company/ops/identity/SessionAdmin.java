package com.company.ops.identity;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * Session administration on top of Spring's SessionRegistry.
 *
 * <p>Login is performed manually by {@link AuthController}, so the registry is
 * fed here instead of by Spring's authentication filter. Sessions are matched
 * by user id, never by {@link UserPrincipal#equals(Object)} — the principal
 * snapshot stored at login (roles, password hash) goes stale when an
 * administrator changes them.</p>
 */
@Component
public class SessionAdmin {

    public static final int MAX_SESSIONS = 3;

    private final SessionRegistry registry;

    public SessionAdmin(SessionRegistry registry) {
        this.registry = registry;
    }

    /** Registers the current request's session and evicts the oldest beyond the cap. */
    public void register(HttpServletRequest request, UserPrincipal principal) {
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            // The anonymous session (if any) must not be reused across identities.
            request.changeSessionId();
        }
        List<SessionInformation> active = activeSessionsOf(principal.userId());
        int excess = active.size() - (MAX_SESSIONS - 1);
        if (excess > 0) {
            active.stream()
                    .sorted(Comparator.comparingLong(info -> info.getLastRequest().getTime()))
                    .limit(excess)
                    .forEach(SessionInformation::expireNow);
        }
        registry.registerNewSession(request.getSession(true).getId(), principal);
    }

    /** Session view for the administration screen; the raw session id never leaves the server. */
    public List<SessionView> sessionsOf(long userId) {
        return activeSessionsOf(userId).stream()
                .sorted(Comparator.comparingLong((SessionInformation info) ->
                        info.getLastRequest().getTime()).reversed())
                .map(info -> new SessionView(
                        mask(info.getSessionId()),
                        info.getLastRequest().toInstant(),
                        info.isExpired()))
                .toList();
    }

    /** Marks every session of the user as expired; the next request gets 401. */
    public int expireSessionsOf(long userId) {
        List<SessionInformation> sessions = activeSessionsOf(userId);
        sessions.forEach(SessionInformation::expireNow);
        return sessions.size();
    }

    public int expireSessionsOfUsers(Collection<Long> userIds) {
        int count = 0;
        for (Long userId : userIds) {
            count += expireSessionsOf(userId);
        }
        return count;
    }

    private List<SessionInformation> activeSessionsOf(long userId) {
        List<SessionInformation> result = new ArrayList<>();
        for (Object principal : registry.getAllPrincipals()) {
            if (principal instanceof UserPrincipal user && user.userId() == userId) {
                result.addAll(registry.getAllSessions(principal, false));
            }
        }
        return result;
    }

    private String mask(String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record SessionView(String id, Instant lastRequest, boolean expired) {
    }
}
