package io.github.egeozdemirr.corebank.generator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Generates one run of synthetic traffic and exits; a failed run exits with a non-zero status. */
@SpringBootApplication
public class SyntheticGeneratorApplication {

    public static void main(String[] args) {
        System.exit(SpringApplication.exit(SpringApplication.run(SyntheticGeneratorApplication.class, args)));
    }
}
