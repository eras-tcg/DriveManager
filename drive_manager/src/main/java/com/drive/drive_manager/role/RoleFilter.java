package com.drive.drive_manager.role;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * A copy with one role answers only its own paths ({@link ServerRole#owns}). It goes last in the security chain, so who
 * has no session still gets its 401. A path of the game that reaches the platform means the game is off (the proxy sends
 * it here when the game's copy does not answer): it says so and, asked by a signed-in player, notes that it is wanted.
 * The same answer comes from a copy that is stopping ({@link RoomsClosing}), whatever its role.
 */
public class RoleFilter extends OncePerRequestFilter {

    /**
     * Not a 503: the site takes 502, 503 and 504 as the whole server asleep and hides itself while it wakes up. A
     * site's version from before this shows the message as the error of what the player tried.
     */
    static final int GAME_OFF_STATUS = HttpServletResponse.SC_CONFLICT;
    static final String GAME_OFF_BODY =
            "{\"code\":\"GAME_OFF\",\"message\":\"La sala de juego se está encendiendo. Prueba de nuevo en un minuto.\"}";

    private final ServerRole role;
    private final GameDemand demand;
    private final RoomsClosing rooms;

    public RoleFilter(ServerRole role, GameDemand demand, RoomsClosing rooms) {
        this.role = role;
        this.demand = demand;
        this.rooms = rooms;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (rooms.isClosing() && ServerRole.isGamePath(path)) {
            gameOff(response);
            return;
        }
        if (role.owns(path)) {
            chain.doFilter(request, response);
            return;
        }
        if (role == ServerRole.GAME) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        if (signedIn()) demand.want();
        gameOff(response);
    }

    private static void gameOff(HttpServletResponse response) throws IOException {
        response.setStatus(GAME_OFF_STATUS);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        response.getOutputStream().write(GAME_OFF_BODY.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean signedIn() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
    }
}
