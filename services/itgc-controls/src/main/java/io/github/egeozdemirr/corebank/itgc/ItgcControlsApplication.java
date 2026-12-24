package io.github.egeozdemirr.corebank.itgc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** IT general controls (P4, ADR-0033): tests the bank's systems and changes none of them. */
@SpringBootApplication
public class ItgcControlsApplication {

    public static void main(String[] args) {
        SpringApplication.run(ItgcControlsApplication.class, args);
    }
}
