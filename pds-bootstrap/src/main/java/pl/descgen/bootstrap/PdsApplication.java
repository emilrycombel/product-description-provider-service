package pl.descgen.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Entry point. Scans only the adapters that carry Spring annotations. */
@SpringBootApplication(scanBasePackages = {"pl.descgen.bootstrap", "pl.descgen.rest", "pl.descgen.ui"})
@EnableConfigurationProperties(PdsProperties.class)
@EnableScheduling
public class PdsApplication {

    public static void main(String[] args) {
        SpringApplication.run(PdsApplication.class, args);
    }
}
