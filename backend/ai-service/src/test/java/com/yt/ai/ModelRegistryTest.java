package com.yt.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import java.sql.Connection;
import java.util.Base64;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class ModelRegistryTest {
    @Test @DisplayName("AC-42 模型凭据只写，达到连续失败阈值后路由备用模型并保留调用记录")
    void savesSecretsAndRoutesOnlyAfterThreshold() throws Exception {
        String password=UUID.randomUUID().toString(), endpoint="https://tokeasy.ai/v1";
        try(GenericContainer<?> mysql=new GenericContainer<>("mysql:8.4").withExposedPorts(3306)
                .withEnv("MYSQL_DATABASE","ai_db").withEnv("MYSQL_USER","tester")
                .withEnv("MYSQL_PASSWORD",password).withEnv("MYSQL_RANDOM_ROOT_PASSWORD","yes")){
            mysql.start();
            DriverManagerDataSource source=new DriverManagerDataSource("jdbc:mysql://"+mysql.getHost()+":"+mysql.getMappedPort(3306)
                    +"/ai_db?allowPublicKeyRetrieval=true&useSSL=false","tester",password);
            try(Connection c=source.getConnection()){
                for(String file:new String[]{"V001__model_tasks.sql","V004__model_connections.sql"})
                    ScriptUtils.executeSqlScript(c,new ClassPathResource("db/migration/"+file));
            }
            JdbcTemplate db=new JdbcTemplate(source);
            TransactionTemplate tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            ModelRegistry registry=new ModelRegistry(db,Base64.getEncoder().encodeToString(new byte[32]),"",endpoint);
            ObjectMapper json=new ObjectMapper();
            String key=UUID.randomUUID().toString();
            ObjectNode connection=json.createObjectNode().put("provider","test").put("endpoint",endpoint).put("enabled",true).put("apiKey",key).put("model","primary");
            tx.execute(s->registry.add(101,10,connection));
            connection.put("model","backup");
            JsonNode inventory=json.valueToTree(tx.execute(s->registry.add(101,10,connection)));
            assertThat(inventory.toString()).doesNotContain(key,"secret_value","apiKey");
            assertThat(db.queryForObject("SELECT LOCATE(?,secret_value) FROM model_connection LIMIT 1",Long.class,key)).isZero();
            ObjectNode route=json.createObjectNode().put("version",inventory.at("/route/version").asText()).put("enabled",true).put("thresholdCount",2)
                    .put("primaryId",inventory.at("/connections/0/id").asText()).put("backupId",inventory.at("/connections/1/id").asText());
            tx.execute(s->registry.route(101,10,route));
            assertThatThrownBy(()->tx.execute(s->registry.route(101,10,route))).hasMessageContaining("409");
            ModelRegistry.Target primary=registry.target(101,"3");
            assertThat(primary.credential).isEqualTo(key);
            assertThat(registry.record(101,primary,"one",false,true,null)).isFalse();
            assertThat(registry.record(101,primary,"two",false,true,null)).isTrue();
            ModelRegistry.Target backup=registry.target(101,"3");
            assertThat(backup.model).isEqualTo("backup");
            registry.record(101,backup,"two",true,false,12L);
            assertThat(json.valueToTree(registry.inventory(101)).at("/connections/1/tokens").asInt()).isEqualTo(12);
            assertThat(json.valueToTree(registry.inventory(102)).at("/connections").size()).isZero();
        }
    }
}
