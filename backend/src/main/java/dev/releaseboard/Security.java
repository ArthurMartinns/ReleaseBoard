package dev.releaseboard;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.security.Principal;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.repository.CrudRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Entity
class LocalAccount {
    @Id @jakarta.persistence.GeneratedValue
    Long id;
    @jakarta.persistence.Column(unique=true, nullable=false)
    String username;
    String passwordHash;
}

interface Accounts extends CrudRepository<LocalAccount, Long> {
    java.util.Optional<LocalAccount> findByUsername(String username);
}

@Configuration
class Security {
    @Bean PasswordEncoder encoder() { return new BCryptPasswordEncoder(12); }

    @Bean UserDetailsService users(Accounts accounts) {
        return username -> accounts.findByUsername(username)
                .map(a -> User.withUsername(a.username).password(a.passwordHash).roles("USER").build())
                .orElseThrow(() -> new UsernameNotFoundException("Conta inválida"));
    }

    @Bean SecurityFilterChain chain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/github/webhook").permitAll()
                .requestMatchers("/", "/index.html", "/assets/**", "/error",
                        "/api/session", "/api/register").permitAll()
                .anyRequest().authenticated())
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/github/webhook"))
            .requestCache(cache -> cache.disable())
            .exceptionHandling(e -> e.authenticationEntryPoint((req,res,ex) -> res.setStatus(401)))
            .formLogin(login -> login.loginProcessingUrl("/api/login")
                .successHandler((req,res,user) -> res.setStatus(204))
                .failureHandler((req,res,ex) -> res.setStatus(401)).permitAll())
            .logout(logout -> logout.logoutUrl("/api/logout")
                .logoutSuccessHandler((req,res,user) -> res.setStatus(204)))
            .build();
    }
}

@RestController
class SessionApi {
    private final Accounts accounts;
    private final PasswordEncoder encoder;

    SessionApi(Accounts accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @GetMapping("/api/session")
    Map<String,String> session(Principal principal, CsrfToken token) {
        return Map.of("username", principal == null ? "" : principal.getName(), "csrf", token.getToken());
    }

    @PostMapping("/api/register")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void register(@RequestParam String username, @RequestParam String password) {
        if (!username.matches("[a-zA-Z0-9_-]{3,32}") || password.isBlank() || password.length() < 10
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var account = new LocalAccount();
        account.username = username;
        account.passwordHash = encoder.encode(password);
        try {
            accounts.save(account);
        } catch (DataIntegrityViolationException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }
}
