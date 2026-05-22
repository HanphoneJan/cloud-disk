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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

@Configuration
public class GatewayConfig {

    private static final Logger log = LoggerFactory.getLogger(GatewayConfig.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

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

    private void loadDefaultRules() {
        Set<GatewayFlowRule> rules = new HashSet<>();
        rules.add(new GatewayFlowRule("object-storage-put")
                .setCount(200)
                .setIntervalSec(1));
        rules.add(new GatewayFlowRule("object-storage-get")
                .setCount(100)
                .setIntervalSec(1));
        rules.add(new GatewayFlowRule("object-storage-list")
                .setCount(50)
                .setIntervalSec(1));
        GatewayRuleManager.loadRules(rules);
        log.info("Loaded {} default Sentinel gateway flow rules", rules.size());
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

        // 首次加载 Nacos 上的规则（如果存在则覆盖默认规则）
        try {
            List<GatewayFlowRule> nacosRules = dataSource.loadConfig();
            if (nacosRules != null && !nacosRules.isEmpty()) {
                Set<GatewayFlowRule> ruleSet = new HashSet<>(nacosRules);
                GatewayRuleManager.loadRules(ruleSet);
                log.info("Loaded {} Sentinel rules from Nacos", ruleSet.size());
            }
        } catch (Exception e) {
            log.warn("Could not load Sentinel rules from Nacos, keeping defaults: {}", e.getMessage());
        }

        // 注册监听器：Nacos 配置变更时自动更新 Sentinel 规则
        dataSource.getProperty().addListener(new PropertyListener<List<GatewayFlowRule>>() {
            @Override
            public void configUpdate(List<GatewayFlowRule> ruleList) {
                if (ruleList != null && !ruleList.isEmpty()) {
                    Set<GatewayFlowRule> ruleSet = new HashSet<>(ruleList);
                    GatewayRuleManager.loadRules(ruleSet);
                    log.info("Sentinel rules updated from Nacos: {} rules loaded", ruleSet.size());
                }
            }

            @Override
            public void configLoad(List<GatewayFlowRule> ruleList) {
                configUpdate(ruleList);
            }
        });
    }
}
