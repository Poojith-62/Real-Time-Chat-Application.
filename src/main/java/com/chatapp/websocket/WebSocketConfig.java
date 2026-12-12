package com.chatapp.websocket;

import jakarta.servlet.ServletContext;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;
import org.apache.tomcat.websocket.server.WsSci;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.WebApplicationContext;

@Configuration
public class WebSocketConfig implements SmartInitializingSingleton {

    private final WebApplicationContext applicationContext;

    public WebSocketConfig(WebApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Bean
    public static WebServerFactoryCustomizer<TomcatServletWebServerFactory> tomcatWebSocketCustomizer() {
        return factory -> factory.addContextCustomizers(
                context -> context.addServletContainerInitializer(new WsSci(), null));
    }

    @Override
    public void afterSingletonsInstantiated() {
        ServletContext servletContext = applicationContext.getServletContext();
        if (servletContext == null) {
            throw new IllegalStateException("ServletContext is not available for WebSocket endpoint registration");
        }
        Object attr = servletContext.getAttribute(ServerContainer.class.getName());
        if (!(attr instanceof ServerContainer serverContainer)) {
            throw new IllegalStateException("Jakarta WebSocket ServerContainer is not available on ServletContext");
        }
        ServerEndpointConfig endpointConfig = ServerEndpointConfig.Builder
                .create(ChatWebSocketEndpoint.class, "/ws/chat")
                .configurator(new SpringEndpointConfigurator(applicationContext))
                .build();
        try {
            serverContainer.addEndpoint(endpointConfig);
        } catch (DeploymentException ex) {
            throw new IllegalStateException("Failed to register WebSocket endpoint /ws/chat", ex);
        }
    }

    private static final class SpringEndpointConfigurator extends ServerEndpointConfig.Configurator {
        private final WebApplicationContext applicationContext;

        private SpringEndpointConfigurator(WebApplicationContext applicationContext) {
            this.applicationContext = applicationContext;
        }

        @Override
        public <T> T getEndpointInstance(Class<T> endpointClass) {
            return applicationContext.getBean(endpointClass);
        }
    }
}
