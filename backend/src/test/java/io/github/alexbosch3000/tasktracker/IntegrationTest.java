package io.github.alexbosch3000.tasktracker;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The whole application on a real PostgreSQL. Spring starts it once for every class that extends this one. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "app.admin-port=0")
public abstract class IntegrationTest {

    protected Instance instance;

    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        TestDatabase.settings(TestDatabase.shared()).forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void instance() {
        instance = new Instance(context);
    }
}
