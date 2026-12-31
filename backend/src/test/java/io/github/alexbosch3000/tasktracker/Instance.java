package io.github.alexbosch3000.tasktracker;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** A running application, called on its two real ports. */
public record Instance(ApplicationContext context) {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** Starts one more application beside the one that Spring shares between the tests. */
    public static ConfigurableApplicationContext start(Map<String, String> settings, String... arguments) {
        SpringApplication application = new SpringApplication(TaskTrackerApplication.class);
        List<String> all = new ArrayList<>(List.of("--server.port=0", "--app.admin-port=0"));
        settings.forEach((name, value) -> all.add("--" + name + "=" + value));
        all.addAll(List.of(arguments));
        return application.run(all.toArray(String[]::new));
    }

    public HttpResponse<String> main(String method, String path, String... headers) {
        return call(0, method, path, headers);
    }

    public HttpResponse<String> admin(String method, String path, String... headers) {
        return call(1, method, path, headers);
    }

    /** `headers`: a name, its value, the next name, and so on. */
    private HttpResponse<String> call(int connector, String method, String path, String... headers) {
        var server = (TomcatWebServer) ((WebServerApplicationContext) context).getWebServer();
        int port = server.getTomcat().getService().findConnectors()[connector].getLocalPort();
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, BodyPublishers.noBody()).timeout(Duration.ofSeconds(20));
        if (headers.length > 0) {
            request.headers(headers);
        }
        try {
            return HTTP.send(request.build(), BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
