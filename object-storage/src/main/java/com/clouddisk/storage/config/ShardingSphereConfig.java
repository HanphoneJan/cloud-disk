package com.clouddisk.storage.config;

import com.zaxxer.hikari.HikariDataSource;
import org.apache.shardingsphere.driver.api.ShardingSphereDataSourceFactory;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.config.mode.ModeConfiguration;
import org.apache.shardingsphere.infra.config.rule.RuleConfiguration;
import org.apache.shardingsphere.readwritesplitting.config.ReadwriteSplittingRuleConfiguration;
import org.apache.shardingsphere.readwritesplitting.config.rule.ReadwriteSplittingDataSourceGroupRuleConfiguration;
import org.apache.shardingsphere.single.config.SingleRuleConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.*;

@Configuration
public class ShardingSphereConfig {

    private static final Logger log = LoggerFactory.getLogger(ShardingSphereConfig.class);

    @Value("${MYSQL_HOST:localhost}")
    private String mysqlHost;
    @Value("${MYSQL_SLAVE_HOST:localhost}")
    private String mysqlSlaveHost;
    @Value("${MYSQL_PORT:33306}")
    private int mysqlPort;
    @Value("${MYSQL_SLAVE_PORT:33307}")
    private int mysqlSlavePort;
    @Value("${MYSQL_USER:root}")
    private String mysqlUser;
    @Value("${MYSQL_PASSWORD:root123}")
    private String mysqlPassword;

    @Bean
    @Primary
    public DataSource shardingSphereDataSource() throws SQLException {
        Map<String, DataSource> dataSourceMap = new LinkedHashMap<>();
        dataSourceMap.put("ds_master", createHikariDataSource("cloud_disk", mysqlHost, mysqlPort));
        dataSourceMap.put("ds_slave", createHikariDataSource("cloud_disk", mysqlSlaveHost, mysqlSlavePort));

        Collection<RuleConfiguration> ruleConfigs = new ArrayList<>();
        ruleConfigs.add(createReadwriteSplittingRule());
        ruleConfigs.add(createSingleRule());

        ModeConfiguration modeConfig = new ModeConfiguration("Standalone", null);

        Properties props = new Properties();
        props.setProperty("sql-show", "false");

        log.info("ShardingSphere DataSource created for object-storage " +
                 "(2 physical datasources, 1 rw-group)");
        return ShardingSphereDataSourceFactory.createDataSource(
                "object-storage", modeConfig, dataSourceMap, ruleConfigs, props);
    }

    private ReadwriteSplittingRuleConfiguration createReadwriteSplittingRule() {
        List<ReadwriteSplittingDataSourceGroupRuleConfiguration> dataSourceGroups = Collections.singletonList(
                new ReadwriteSplittingDataSourceGroupRuleConfiguration(
                        "rw_ds", "ds_master", Arrays.asList("ds_slave"), "round_robin")
        );

        Map<String, AlgorithmConfiguration> loadBalancers = new LinkedHashMap<>();
        loadBalancers.put("round_robin",
                new AlgorithmConfiguration("ROUND_ROBIN", new Properties()));

        return new ReadwriteSplittingRuleConfiguration(dataSourceGroups, loadBalancers);
    }

    private SingleRuleConfiguration createSingleRule() {
        SingleRuleConfiguration rule = new SingleRuleConfiguration();
        rule.setTables(Collections.singletonList("*.*"));
        rule.setDefaultDataSource("rw_ds");
        return rule;
    }

    private HikariDataSource createHikariDataSource(String database, String host, int port) {
        HikariDataSource ds = new HikariDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setJdbcUrl(String.format(
                "jdbc:mysql://%s:%d/%s?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC",
                host, port, database));
        ds.setUsername(mysqlUser);
        ds.setPassword(mysqlPassword);
        ds.setMaximumPoolSize(10);
        ds.setMinimumIdle(2);
        return ds;
    }
}
