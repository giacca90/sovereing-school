package com.sovereingschool.back_streaming.Configurations;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TomcatConfig {

    @Value("${server.http.port:8091}")
    private int httpPort;

    @Value("${app.server.tomcat.threads.min-spare:2}")
    private int minSpareThreads;

    @Value("${app.server.tomcat.threads.max:30}")
    private int maxThreads;

    @Value("${app.server.tomcat.max-connections:200}")
    private int maxConnections;

    @Value("${app.server.tomcat.accept-count:25}")
    private int acceptCount;

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> servletContainer() {
        return factory -> {
            if (httpPort >= 0) {
                Connector httpConnector = new Connector(
                        org.springframework.boot.tomcat.TomcatWebServerFactory.DEFAULT_PROTOCOL);
                httpConnector.setScheme("http");
                httpConnector.setPort(httpPort);
                httpConnector.setSecure(false);
                factory.addAdditionalConnectors(httpConnector);
            }

            factory.addConnectorCustomizers(connector -> {
                if (connector.getProtocolHandler() instanceof Http11NioProtocol protocol) {
                    protocol.setMinSpareThreads(minSpareThreads);
                    protocol.setMaxThreads(maxThreads);
                    protocol.setMaxConnections(maxConnections);
                    protocol.setAcceptCount(acceptCount);
                }
            });
        };
    }
}