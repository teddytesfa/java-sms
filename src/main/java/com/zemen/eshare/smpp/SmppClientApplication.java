package com.zemen.eshare.smpp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SmppClientApplication {
    public static void main(String[] args) {
        loadDotenv();
        SpringApplication.run(SmppClientApplication.class, args);
    }

    private static void loadDotenv() {
        java.nio.file.Path path = java.nio.file.Paths.get(".env");
        if (java.nio.file.Files.exists(path)) {
            try {
                java.util.List<String> lines = java.nio.file.Files.readAllLines(path);
                for (String line : lines) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int eqIdx = line.indexOf('=');
                    if (eqIdx > 0) {
                        String key = line.substring(0, eqIdx).trim();
                        String value = line.substring(eqIdx + 1).trim();
                        // Remove surrounding quotes if present
                        if (value.startsWith("\"") && value.endsWith("\"")) {
                            value = value.substring(1, value.length() - 1);
                        } else if (value.startsWith("'") && value.endsWith("'")) {
                            value = value.substring(1, value.length() - 1);
                        }
                        System.setProperty(key, value);
                    }
                }
            } catch (java.io.IOException e) {
                System.err.println("Warning: Could not load .env file: " + e.getMessage());
            }
        }
    }
}
