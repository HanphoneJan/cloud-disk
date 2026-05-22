package com.clouddisk.gateway.config;

import io.netty.channel.ChannelOption;
import org.springframework.boot.web.embedded.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class NettyServerConfig {

    @Bean
    public WebServerFactoryCustomizer<NettyReactiveWebServerFactory> nettyBacklogCustomizer() {
        return factory -> factory.addServerCustomizers(httpServer ->
                httpServer.option(ChannelOption.SO_BACKLOG, 4096)
        );
    }
}
