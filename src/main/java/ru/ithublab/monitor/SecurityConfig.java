package ru.ithublab.monitor;

import java.nio.charset.StandardCharsets;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {
    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/error").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/services").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/services", "/api/services/**")
                            .hasAnyRole("ADMIN", "VIEWER")
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .build();
    }

    @Bean
    BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService databaseUsers(JdbcClient jdbc) {
        return username -> jdbc.sql("SELECT username, password_hash, role FROM app_user WHERE username = :name")
                .param("name", username)
                .query((row, number) -> User.withUsername(row.getString("username"))
                        .password(row.getString("password_hash"))
                        .roles(row.getString("role")).build())
                .optional()
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    @Bean
    ApplicationRunner bootstrapUsers(JdbcClient jdbc, BCryptPasswordEncoder passwords,
                                     MonitorApplication.Settings settings) {
        return args -> {
            boolean hasAdmin = jdbc.sql("SELECT EXISTS (SELECT 1 FROM app_user WHERE role = 'ADMIN')")
                    .query(Boolean.class).single();
            if (!settings.adminPassword().isEmpty()) {
                createUser(jdbc, passwords, settings.adminUser(), settings.adminPassword(), "ADMIN");
            } else if (!hasAdmin) {
                throw new IllegalArgumentException("Set MONITOR_ADMIN_PASSWORD for the first start");
            }
            if (!settings.readerPassword().isEmpty()) {
                createUser(jdbc, passwords, settings.readerUser(), settings.readerPassword(), "VIEWER");
            }
        };
    }

    private void createUser(JdbcClient jdbc, BCryptPasswordEncoder passwords,
                            String username, String password, String role) {
        if (!username.matches("[a-zA-Z0-9._-]{1,80}") || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Use a valid account name and a 12–72 byte password");
        }
        jdbc.sql("""
                INSERT INTO app_user(username, password_hash, role) VALUES (:name, :password, :role)
                ON CONFLICT (username) DO NOTHING
                """)
                .param("name", username)
                .param("password", passwords.encode(password))
                .param("role", role)
                .update();
    }
}
