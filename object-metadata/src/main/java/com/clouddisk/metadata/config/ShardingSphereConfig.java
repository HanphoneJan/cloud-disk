package com.clouddisk.metadata.config;

import com.zaxxer.hikari.HikariDataSource;
import org.apache.shardingsphere.driver.api.ShardingSphereDataSourceFactory;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.config.mode.ModeConfiguration;
import org.apache.shardingsphere.infra.config.mode.ModeConfiguration;
import org.apache.shardingsphere.infra.config.rule.RuleConfiguration;
import org.apache.shardingsphere.readwritesplitting.config.ReadwriteSplittingRuleConfiguration;
import org.apache.shardingsphere.readwritesplitting.config.rule.ReadwriteSplittingDataSourceGroupRuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.ShardingRuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.rule.ShardingTableRuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.strategy.sharding.StandardShardingStrategyConfiguration;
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

    @Value("${MYSQL_HOST:mysql}")
    private String mysqlHost;
    @Value("${MYSQL_SLAVE_HOST:mysql-slave}")
    private String mysqlSlaveHost;
    @Value("${MYSQL_PORT:3306}")
    private int mysqlPort;
    @Value("${MYSQL_SLAVE_PORT:3306}")
    private int mysqlSlavePort;
    @Value("${MYSQL_USER:root}")
    private String mysqlUser;
    @Value("${MYSQL_PASSWORD:root123}")
    private String mysqlPassword;

    @Bean
    @Primary
    public DataSource shardingSphereDataSource() throws SQLException {
        Map<String, DataSource> dataSourceMap = new LinkedHashMap<>();

        // 非分片表读写分离（cloud_disk 库：user_info, bucket_info, share_link 等）
        dataSourceMap.put("ds_master", createHikariDataSource("cloud_disk", mysqlHost, mysqlPort));
        dataSourceMap.put("ds_slave", createHikariDataSource("cloud_disk", mysqlSlaveHost, mysqlSlavePort));

        // 分片 0 读写分离（cloud_disk_0 库：object_info 分片）
        dataSourceMap.put("ds0_master", createHikariDataSource("cloud_disk_0", mysqlHost, mysqlPort));
        dataSourceMap.put("ds0_slave", createHikariDataSource("cloud_disk_0", mysqlSlaveHost, mysqlSlavePort));

        // 分片 1 读写分离（cloud_disk_1 库：object_info 分片）
        dataSourceMap.put("ds1_master", createHikariDataSource("cloud_disk_1", mysqlHost, mysqlPort));
        dataSourceMap.put("ds1_slave", createHikariDataSource("cloud_disk_1", mysqlSlaveHost, mysqlSlavePort));

        Collection<RuleConfiguration> ruleConfigs = new ArrayList<>();
        ruleConfigs.add(createReadwriteSplittingRule());
        ruleConfigs.add(createShardingRule());
        ruleConfigs.add(createSingleRule());

        ModeConfiguration modeConfig = new ModeConfiguration("Standalone", null);

        Properties props = new Properties();
        props.setProperty("sql-show", "false");

        log.info("ShardingSphere DataSource created for object-metadata " +
                 "(6 physical datasources, 3 rw-groups, object_info sharded by bucket_id % 2)");
        return ShardingSphereDataSourceFactory.createDataSource(
                "object-metadata", modeConfig, dataSourceMap, ruleConfigs, props);
    }

    private ReadwriteSplittingRuleConfiguration createReadwriteSplittingRule() {
        List<ReadwriteSplittingDataSourceGroupRuleConfiguration> dataSourceGroups = Arrays.asList(
                new ReadwriteSplittingDataSourceGroupRuleConfiguration(
                        "rw_default", "ds_master", Arrays.asList("ds_slave"), "round_robin"),
                new ReadwriteSplittingDataSourceGroupRuleConfiguration(
                        "rw_0", "ds0_master", Arrays.asList("ds0_slave"), "round_robin"),
                new ReadwriteSplittingDataSourceGroupRuleConfiguration(
                        "rw_1", "ds1_master", Arrays.asList("ds1_slave"), "round_robin")
        );

        Map<String, AlgorithmConfiguration> loadBalancers = new LinkedHashMap<>();
        loadBalancers.put("round_robin",
                new AlgorithmConfiguration("ROUND_ROBIN", new Properties()));

        return new ReadwriteSplittingRuleConfiguration(dataSourceGroups, loadBalancers);
    }

    private ShardingRuleConfiguration createShardingRule() {
        ShardingTableRuleConfiguration tableRule = new ShardingTableRuleConfiguration(
                "object_info", "rw_$->{0..1}.object_info");
        tableRule.setDatabaseShardingStrategy(
                new StandardShardingStrategyConfiguration("bucket_id", "object_info_mod"));

        ShardingRuleConfiguration shardingRule = new ShardingRuleConfiguration();
        shardingRule.getTables().add(tableRule);

        Properties inlineProps = new Properties();
        inlineProps.setProperty("algorithm-expression", "rw_$->{bucket_id % 2}");
        shardingRule.getShardingAlgorithms().put("object_info_mod",
                new AlgorithmConfiguration("INLINE", inlineProps));

        return shardingRule;
    }

    private SingleRuleConfiguration createSingleRule() {
        SingleRuleConfiguration rule = new SingleRuleConfiguration();
        rule.setTables(Collections.singletonList("*.*"));
        rule.setDefaultDataSource("rw_default");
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
