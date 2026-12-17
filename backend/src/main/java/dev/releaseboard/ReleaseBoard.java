package dev.releaseboard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ReleaseBoard {
    // NIO2 evita a conexão de loopback usada pelo seletor NIO no Windows.
    @Bean
    TomcatServletWebServerFactory webServer() {
        var factory = new TomcatServletWebServerFactory();
        factory.setProtocol("org.apache.coyote.http11.Http11Nio2Protocol");
        return factory;
    }

    public static void main(String[] args) {
        SpringApplication.run(ReleaseBoard.class, args);
    }
}
