package io.github.egeozdemirr.corebank.aml;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Transaction monitoring (P4, ADR-0028). */
@SpringBootApplication
public class AmlMonitorApplication {

    public static void main(String[] args) {
        SpringApplication.run(AmlMonitorApplication.class, args);
    }
}
