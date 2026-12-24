package de.vornfahren;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VornfahrenApplication {
    public static void main(String[] args) {
        SpringApplication.run(VornfahrenApplication.class, args);
    }
}
