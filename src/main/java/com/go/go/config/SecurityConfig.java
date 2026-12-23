package com.go.go.config;

import jakarta.servlet.DispatcherType;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import com.go.go.auth.config.JwtAuthenticationFilter;
import com.go.go.auth.services.impl.OAuth2SuccessHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

    private static final String[] SWAGGER_PATHS = {
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**"
    };

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final OAuth2SuccessHandler oauth2SuccessHandler;
    private final ClientRegistrationRepository clientRegistrationRepository;

    public SecurityConfig() {
        this.jwtAuthenticationFilter = null;
        this.oauth2SuccessHandler = null;
        this.clientRegistrationRepository = null;
    }

    @Autowired
    public SecurityConfig(Environment environment, ObjectProvider<JwtAuthenticationFilter> jwtAuthenticationFilter,
                          ObjectProvider<OAuth2SuccessHandler> oauth2SuccessHandler,
                          ObjectProvider<ClientRegistrationRepository> clientRegistrationRepository) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter.getIfAvailable();
        if (googleOAuthConfigured(environment)) {
            this.oauth2SuccessHandler = oauth2SuccessHandler.getIfAvailable();
            this.clientRegistrationRepository = clientRegistrationRepository.getIfAvailable();
        } else {
            this.oauth2SuccessHandler = null;
            this.clientRegistrationRepository = null;
        }
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        var security = http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> {
                    authorize
                            .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                            .requestMatchers(SWAGGER_PATHS).permitAll()
                            // Allow /ws/chat/** HTTP/SockJS handshake through Spring Security; JWT auth is
                            // enforced at STOMP CONNECT
                            .requestMatchers("/health", "/api/public/**", "/api/v1/auth/**", "/ws/chat/**").permitAll();
                    authorize.anyRequest().authenticated();
                })
                .formLogin(formLogin -> formLogin.disable())
                .httpBasic(httpBasic -> httpBasic.disable())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> response.sendError(401,
                                "Authentication is required")));
        if (jwtAuthenticationFilter != null) {
            security.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        }
        if (oauth2SuccessHandler != null && clientRegistrationRepository != null) {
            security.oauth2Login(oauth2 -> oauth2.successHandler(oauth2SuccessHandler));
        }
        return security.build();
    }

    private boolean googleOAuthConfigured(Environment environment) {
        String clientId = environment.getProperty("spring.security.oauth2.client.registration.google.client-id", "");
        String clientSecret = environment.getProperty("spring.security.oauth2.client.registration.google.client-secret",
                "");
        return !clientId.isBlank() && !clientSecret.isBlank()
                && !clientId.contains("${") && !clientSecret.contains("${");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origin-patterns:http://localhost:3000,http://localhost:3001}") List<String> allowedOriginPatterns) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(allowedOriginPatterns);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // Include Idempotency-Key so browser CORS preflight succeeds on retry-safe POST
        // /chat-channels requests
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Origin", "X-Requested-With",
                "X-Actor-Account-Id", "Idempotency-Key"));
        configuration.setExposedHeaders(List.of("Location"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
