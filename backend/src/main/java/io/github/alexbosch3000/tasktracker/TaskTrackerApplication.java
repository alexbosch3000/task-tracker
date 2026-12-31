package io.github.alexbosch3000.tasktracker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/** Each direct sub-package is a module. Who may use whom: docs/architecture.md, checked by ModularityTest. */
// Without the exclusion, Spring Boot creates a user and writes its password in the logs.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class TaskTrackerApplication {

    protected TaskTrackerApplication() {
        // Created by Spring only.
    }

    public static void main(String[] args) {
        SpringApplication.run(TaskTrackerApplication.class, args);
    }
}
