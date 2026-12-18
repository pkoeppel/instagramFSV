package org.fsv.instagramuploader.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SecurityUsersProperties.class)
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    public UserDetailsService userDetailsService(SecurityUsersProperties properties) {
        List<UserDetails> users = properties.users().entrySet().stream()
                .map(entry -> User.withUsername(entry.getKey())
                        .password(entry.getValue().password())
                        .roles(entry.getValue().role())
                        .build())
                .toList();
        return new InMemoryUserDetailsManager(users);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CookieCsrfTokenRepository tokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        CsrfTokenRequestAttributeHandler requestHandler = new CsrfTokenRequestAttributeHandler();
        requestHandler.setCsrfRequestAttributeName(null);

        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/error", "/login.html", "/js/login.js", "/style.css", "/access-denied.html").permitAll()
                .requestMatchers(
                        "/pages/players.html",
                        "/pages/addTeam.html",
                        "/pages/changeTemplates.html",
                        "/pages/coordinates.html",
                        "/savePlayer",
                        "/updatePlayers",
                        "/deletePlayer/**",
                        "/updateClub",
                        "/deleteClub",
                        "/postNewTeam",
                        "/updateTeamInfo",
                        "/getFonts",
                        "/getFontPreview",
                        "/getCoordinates",
                        "/updateCoordinates"
                ).hasRole("ADMIN")
                .requestMatchers(
                        "/pages/youth/**",
                        "/getAllYouthMatches",
                        "/postMatchFilesYouth",
                        "/postYouthResults",
                        "/deleteMatchEntry",
                        "/download/youth/**"
                ).hasAnyRole("ADMIN", "YOUTH_WORKER")
                .requestMatchers(
                        "/pages/men/**",
                        "/pages/birthday.html",
                        "/getAllMenMatches",
                        "/getMenMatchDetails",
                        "/postMenMatchResult",
                        "/postMenHalftime",
                        "/postMenFinish",
                        "/postMenLineup",
                        "/postMatchMen",
                        "/preview/men/**",
                        "/sendMenMatchPicture",
                        "/resetMenMatchPictures",
                        "/zip-download/**",
                        "/download/**",
                        "/getPlayers",
                        "/getPlayerImages",
                        "/getBirthdayPlayers",
                        "/getBirthdayPreview",
                        "/sendBirthdayTelegram"
                ).hasAnyRole("ADMIN", "MEN_WORKER")
                .requestMatchers(
                        "/getMatches",
                        "/getNextMatches",
                        "/getAllTeams",
                        "/getTeamData",
                        "/getBackgroundImage",
                        "/getCurrentUser"
                ).authenticated()
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/login.html")
                .loginProcessingUrl("/login")
                .failureUrl("/login.html?error")
                .permitAll()
            )
            .logout(logout -> logout.logoutSuccessUrl("/login.html?logout"))
            .exceptionHandling(exceptions -> exceptions.accessDeniedPage("/access-denied.html"))
            .csrf(csrf -> csrf
                .csrfTokenRepository(tokenRepository)
                .csrfTokenRequestHandler(requestHandler)
            )
            .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class);

        return http.build();
    }

    private static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
                throws ServletException, IOException {
            CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (csrfToken != null) {
                csrfToken.getToken();
            }
            filterChain.doFilter(request, response);
        }
    }
}
