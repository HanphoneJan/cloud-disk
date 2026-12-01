package com.clouddisk.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.datasource.Converter;
import com.alibaba.csp.sentinel.datasource.nacos.NacosDataSource;
import com.alibaba.csp.sentinel.property.PropertyListener;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
public class GatewayConfig {

    private static final Logger log = LoggerFactory.getLogger(GatewayConfig.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ObjectProvider<RouteDefinitionLocator> routeDefinitionLocatorProvider;

    public GatewayConfig(ObjectProvider<RouteDefinitionLocator> routeDefinitionLocatorProvider) {
        this.routeDefinitionLocatorProvider = routeDefinitionLocatorProvider;
    }

    @Value("${NACOS_SERVER:localhost:38848}")
    private String nacosServer;

    @Value("${NACOS_NAMESPACE:public}")
    private String nacosNamespace;

    private static final String DATA_ID = "sentinel-rules.json";
    private static final String GROUP = "DEFAULT_GROUP";

    @PostConstruct
    public void initSentinelRules() {
        // 1. 先加载硬编码默认规则，确保启动时就有限流保护
        loadDefaultRules();

        // 2. 注册 Nacos 动态数据源，支持运行时热更新
        try {
            registerNacosDataSource();
            log.info("Sentinel Nacos datasource registered: dataId={}, group={}, server={}",
                    DATA_ID, GROUP, nacosServer);
        } catch (Exception e) {
            log.warn("Failed to register Nacos datasource for Sentinel rules, "
                    + "using default hardcoded rules only. Error: {}", e.getMessage());
        }
    }

    /**
     * 硬编码兜底规则。Sentinel 网关适配器拿 <b>route id</b> 当资源名，
     * 所以这里的字符串必须和 application.yml 里 routes[].id 逐字一致；
     * 对不上的规则不会报错，也不会生效。启动后的自检见
     * {@link #warnOnUnmatchedRuleResources()}。
     */
    private void loadDefaultRules() {
        Set<GatewayFlowRule> rules = defaultRules();
        GatewayRuleManager.loadRules(rules);
        log.info("Loaded {} default Sentinel gateway flow rules", rules.size());
    }

    private Set<GatewayFlowRule> defaultRules() {
        Set<GatewayFlowRule> rules = new HashSet<>();
        // PUT / DELETE / POST（PutObject、DeleteObject、CopyObject…）
        rules.add(new GatewayFlowRule("object-storage-write")
                .setCount(200)
                .setIntervalSec(1));
        // Init / Part / Complete / Abort，分片上传的字节量主要走这几条
        rules.add(new GatewayFlowRule("multipart-uploads")
                .setCount(200)
                .setIntervalSec(1));
        // GetObject / HeadObject
        rules.add(new GatewayFlowRule("object-storage-get")
                .setCount(100)
                .setIntervalSec(1));
        // ListObjectsV2
        rules.add(new GatewayFlowRule("list-objects")
                .setCount(50)
                .setIntervalSec(1));
        return rules;
    }

    /**
     * Nacos 上的规则按资源名覆盖基线，而不是整体替换。
     * 整体替换时，一份过期的 sentinel-rules.json（比如还挂着改名前的 route id）
     * 会把没提到的路由一起冲掉，限流静默消失；按资源名合并后，
     * 它最多只影响自己声明的那几条，对不上的由启动自检打 warn。
     */
    private void applyNacosRules(List<GatewayFlowRule> nacosRules) {
        if (nacosRules == null || nacosRules.isEmpty()) {
            return;
        }
        Set<String> overridden = nacosRules.stream()
                .map(GatewayFlowRule::getResource)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<GatewayFlowRule> merged = defaultRules();
        merged.removeIf(rule -> overridden.contains(rule.getResource()));
        merged.addAll(nacosRules);
        GatewayRuleManager.loadRules(merged);
        log.info("Applied {} Sentinel gateway rules ({} from Nacos, rest defaults)",
                merged.size(), nacosRules.size());
    }

    /**
     * 规则按资源名匹配 route id，名字对不上时 Sentinel 静默跳过。
     * 这里在启动完成后把已加载的规则和真实路由表对一遍，只打 warn。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warnOnUnmatchedRuleResources() {
        RouteDefinitionLocator routeDefinitionLocator = routeDefinitionLocatorProvider.getIfAvailable();
        if (routeDefinitionLocator == null) {
            return;
        }
        Set<String> routeIds;
        try {
            routeIds = routeDefinitionLocator.getRouteDefinitions()
                    .map(RouteDefinition::getId)
                    .collect(Collectors.toSet())
                    .block(Duration.ofSeconds(5));
        } catch (Exception e) {
            log.warn("Could not read route definitions to verify Sentinel rules: {}", e.getMessage());
            return;
        }
        if (routeIds == null || routeIds.isEmpty()) {
            return;
        }
        for (GatewayFlowRule rule : GatewayRuleManager.getRules()) {
            if (!routeIds.contains(rule.getResource())) {
                log.warn("Sentinel rule resource '{}' matches no route id and will never take effect. "
                        + "Known route ids: {}", rule.getResource(), routeIds);
            }
        }
    }

    private void registerNacosDataSource() {
        Properties props = new Properties();
        props.setProperty(PropertyKeyConst.SERVER_ADDR, nacosServer);
        // public namespace 在 Nacos SDK 中对应空字符串
        if (!"public".equals(nacosNamespace)) {
            props.setProperty(PropertyKeyConst.NAMESPACE, nacosNamespace);
        }

        Converter<String, List<GatewayFlowRule>> converter = source -> {
            try {
                return objectMapper.readValue(source, new TypeReference<List<GatewayFlowRule>>() {});
            } catch (Exception e) {
                log.error("Failed to parse Sentinel rules from Nacos: {}", e.getMessage());
                return List.of();
            }
        };

        NacosDataSource<List<GatewayFlowRule>> dataSource =
                new NacosDataSource<>(props, GROUP, DATA_ID, converter);

        // 首次加载 Nacos 上的规则（按资源名覆盖默认规则）
        try {
            applyNacosRules(dataSource.loadConfig());
        } catch (Exception e) {
            log.warn("Could not load Sentinel rules from Nacos, keeping defaults: {}", e.getMessage());
        }

        // 注册监听器：Nacos 配置变更时自动更新 Sentinel 规则
        dataSource.getProperty().addListener(new PropertyListener<List<GatewayFlowRule>>() {
            @Override
            public void configUpdate(List<GatewayFlowRule> ruleList) {
                applyNacosRules(ruleList);
            }

            @Override
            public void configLoad(List<GatewayFlowRule> ruleList) {
                configUpdate(ruleList);
            }
        });
    }
}
