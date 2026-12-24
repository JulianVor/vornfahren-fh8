package de.vornfahren.account;

import org.springframework.boot.webmvc.autoconfigure.WebMvcRegistrations;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.ServletInvocableHandlerMethod;

/**
 * Haengt {@link AccessCheck} zwischen das Einlesen der Anfrage und den Aufruf des Endpunkts. Dort wird genau das geprueft,
 * was der Endpunkt erhaelt; eine andere Schreibweise einer Kennung kann daran nicht vorbeifuehren.
 */
@Configuration
public class AccessWebConfig {

    @Bean
    WebMvcRegistrations accessCheckedEndpoints(AccessCheck check) {
        return new WebMvcRegistrations() {
            @Override
            public RequestMappingHandlerAdapter getRequestMappingHandlerAdapter() {
                return new RequestMappingHandlerAdapter() {
                    @Override
                    protected ServletInvocableHandlerMethod createInvocableHandlerMethod(HandlerMethod handlerMethod) {
                        return new ServletInvocableHandlerMethod(handlerMethod) {
                            @Override
                            protected Object doInvoke(Object... args) throws Exception {
                                check.verify(handlerMethod, args);
                                return super.doInvoke(args);
                            }
                        };
                    }
                };
            }
        };
    }
}
