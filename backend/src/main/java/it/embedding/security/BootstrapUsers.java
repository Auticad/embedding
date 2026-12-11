package it.embedding.security;

import java.security.SecureRandom;
import java.util.Base64;

import it.embedding.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Crea i due utenti dell'app al primo avvio. Le password vengono da secret/variabili d'ambiente;
 * se mancano ne viene generata una casuale, mostrata UNA volta nel log.
 */
@Component
public class BootstrapUsers implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapUsers.class);

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final AppProperties props;

    public BootstrapUsers(JdbcClient jdbc, PasswordEncoder encoder, AppProperties props) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        var b = props.bootstrap();
        ensure(b.adminUsername(), b.adminPassword(), "ADMIN");
        ensure(b.userUsername(), b.userPassword(), "USER");
    }

    private void ensure(String username, String configuredPassword, String role) {
        boolean exists = jdbc.sql("SELECT count(*) FROM app_user WHERE username = ?").param(username)
                .query(Long.class).single() > 0;
        if (exists) {
            return;
        }
        String password = configuredPassword;
        boolean generated = false;
        if (password == null || password.isBlank()) {
            byte[] raw = new byte[18];
            new SecureRandom().nextBytes(raw);
            password = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            generated = true;
        }
        jdbc.sql("INSERT INTO app_user (username, password_hash, role) VALUES (?, ?, ?)")
                .params(username, encoder.encode(password), role).update();
        if (generated) {
            log.warn("Utente '{}' creato con password generata (mostrata una sola volta): {}", username, password);
        } else {
            log.info("Utente '{}' creato con la password configurata", username);
        }
    }
}
