package com.drive.drive_manager.service;

import com.drive.drive_manager.role.ServerRole;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * When someone last used the site: any API request or simulator action, except the checks that only ask whether the server
 * is up. A server that sleeps uses it to decide when nobody is left (GET /api/system/activity).
 */
@Component
public class ActivityTracker extends OncePerRequestFilter {

    /** Asked by the warm-up page and the idle check: they do not count as someone using the site. */
    private static final Set<String> NOT_ACTIVITY = Set.of("/api/drive/health", ServerRole.GAME_HEALTH, ServerRole.ACTIVITY);

    private final AtomicLong lastActivity = new AtomicLong(System.currentTimeMillis());
    private volatile boolean used;
    private final Instant startedAt = Instant.now();

    public void touch() {
        used = true;
        lastActivity.set(System.currentTimeMillis());
    }

    public long idleSeconds() {
        return (System.currentTimeMillis() - lastActivity.get()) / 1000;
    }

    /** Seconds since someone last used the site; null while nobody has since this copy started (idleSeconds counts the start). */
    public Long usedSecondsAgo() {
        return used ? idleSeconds() : null;
    }

    public Instant startedAt() {
        return startedAt;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getRequestURI().startsWith("/api/") && !NOT_ACTIVITY.contains(request.getRequestURI())) touch();
        chain.doFilter(request, response);
    }
}
