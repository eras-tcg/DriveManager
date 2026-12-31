package com.drive.drive_manager.config;

import com.drive.drive_manager.role.GameDemand;
import com.drive.drive_manager.role.RoleFilter;
import com.drive.drive_manager.role.RoomsClosing;
import com.drive.drive_manager.role.ServerRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.stream.Stream;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Value("${cors.allowed-origins}")
    private List<String> allowedOrigins;

    /** The Android app's WebView (Capacitor serves the page at https://localhost): always allowed, whatever the environment lists. */
    @Value("${cors.app-origins:https://localhost}")
    private List<String> appOrigins;

    private final JwtAuthFilter jwtAuthFilter;
    private final ServerRole role;
    private final GameDemand gameDemand;
    private final RoomsClosing roomsClosing;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter, Environment env, GameDemand gameDemand, RoomsClosing roomsClosing) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.role = ServerRole.of(env);
        this.gameDemand = gameDemand;
        this.roomsClosing = roomsClosing;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        // A copy with one role answers only its own paths; the whole server, all of them; and a copy that stops, no room
        http.addFilterAfter(new RoleFilter(role, gameDemand, roomsClosing), AuthorizationFilter.class);
        return http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // A request that failed is forwarded to the error page without its session: it must answer
                        // the real error (500, 404), never a 401 that signs the player out
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        // The whole site needs a session: only the deploy health check, the card images, the idle
                        // check and the simulator socket are open.
                        .requestMatchers(HttpMethod.GET, "/api/drive/health").permitAll()
                        // The finished card drawn by the editor: a card image, as public as the ones in R2
                        .requestMatchers(HttpMethod.GET, "/api/cards/*/render").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/cards/*/shine").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/cards/*/creature").permitAll()
                        // An edition's cover kept in the local folder (local development): as public as one in R2
                        .requestMatchers(HttpMethod.GET, "/api/drive/editions/image/*").permitAll()
                        // A server that sleeps asks it to know whether anybody is still using the site
                        .requestMatchers(HttpMethod.GET, ServerRole.ACTIVITY).permitAll()
                        // Whether the rooms are up: the game's deploy check
                        .requestMatchers(HttpMethod.GET, ServerRole.GAME_HEALTH).permitAll()
                        .requestMatchers("/ws/**").permitAll()
                        .anyRequest().authenticated()
                )
                // No valid session (expired or missing token): 401, so the site signs out; 403 stays for a valid session without the permission
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        return corsSource(allowedOrigins, appOrigins);
    }

    /**
     * /api/** for the configured origins plus the Android app's. The site's own pages are same-origin (the proxy's
     * forwarded headers, server.forward-headers-strategy) and never need it. The app sends its session as a bearer
     * token (no cookies), so allowing its origin lets nothing reach the API without one.
     */
    static CorsConfigurationSource corsSource(List<String> allowedOrigins, List<String> appOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Stream.concat(allowedOrigins.stream(), appOrigins.stream())
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .distinct()
                .toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
