package io.github.alexbosch3000.tasktracker.platform;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * Second port of the same application. `management.server.port` would open one too, but for the actuator only:
 * the controllers of /admin/v1 would then need their own context, JSON settings and error handling.
 */
@Component
class AdminPort implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    private final Connector connector = new Connector();

    AdminPort(@Value("${app.admin-port}") int port) {
        connector.setPort(port);
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.addAdditionalConnectors(connector);
    }

    /** The port that received the request, whatever the `Host` and `X-Forwarded-*` headers say. */
    boolean received(HttpServletRequest request) {
        return request.getLocalPort() == connector.getLocalPort();
    }
}
