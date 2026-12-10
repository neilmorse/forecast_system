package com.yt.curriculum;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.GenericContainer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class CourseCatalogTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test @DisplayName("AC-41/AC-36 同名历史课程和不同体系独立，直接建课草稿获批后才生效，重复同步不重复计数")
    void migratesExistingCourseAndPublishesOnlyApprovedDraft() throws Exception {
        String password=UUID.randomUUID().toString();
        try(GenericContainer<?> mysql=new GenericContainer<>("mysql:8.4").withExposedPorts(3306)
                .withEnv("MYSQL_DATABASE","curriculum_db").withEnv("MYSQL_USER","tester")
                .withEnv("MYSQL_PASSWORD",password).withEnv("MYSQL_RANDOM_ROOT_PASSWORD","yes")) {
            mysql.start();
            DriverManagerDataSource source=new DriverManagerDataSource("jdbc:mysql://"+mysql.getHost()+":"+mysql.getMappedPort(3306)
                    +"/curriculum_db?allowPublicKeyRetrieval=true&useSSL=false","tester",password);
            JdbcTemplate db=new JdbcTemplate(source);
            try(Connection connection=source.getConnection()) {
                migrate(connection,"V001__curriculum_approval.sql");
                db.update("INSERT INTO effective_course(scope_id,name,body,skills,version) VALUES (101,'软件工程','原内容','原技能',1)");
                migrate(connection,"V002__coverage_and_model_grants.sql");
                migrate(connection,"V003__course_systems.sql");
            }
            TransactionTemplate tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            CourseCatalog catalog=new CourseCatalog(db,json);
            CourseWorkflow workflow=new CourseWorkflow(db);
            ObjectNode system=json.createObjectNode().put("major","软件工程").put("academicYear","2027-2028").put("version","V1");
            long id=Long.parseLong(tx.execute(s->catalog.createSystem(101,11,system)).get("id"));
            ObjectNode input=json.createObjectNode().put("name","软件工程").put("code","SE-201").put("category","专业核心课").put("semester",1);
            long draft=Long.parseLong(tx.execute(s->catalog.createCourse(101,id,11,input)).get("id"));
            assertThatThrownBy(()->tx.execute(s->catalog.createCourse(101,id,11,input))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
            assertThatThrownBy(()->tx.execute(s->catalog.createCourse(102,id,11,input))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
            assertThat(workflow.courses(101)).hasSize(1);
            assertThat(workflow.drafts(101,12,false)).isEmpty();
            ObjectNode submit=json.createObjectNode().put("action","SUBMIT").put("version","1").put("body","能力目标").put("skills","需求分析");
            ObjectNode syllabus=submit.putObject("syllabus").put("outline","课程大纲");
            syllabus.putArray("points").addObject().put("name","需求分析").put("code","KP-1");
            syllabus.putArray("units").addObject().put("name","需求工程").put("hours",8);
            tx.execute(s->workflow.transition(101,draft,11,false,submit));
            assertThat(workflow.courses(101)).hasSize(1);
            ObjectNode approve=json.createObjectNode().put("action","APPROVE").put("reason","已核对").put("version","2");
            assertThatThrownBy(()->tx.execute(s->workflow.transition(101,draft,11,true,approve))).hasMessageContaining("403");
            tx.execute(s->workflow.transition(101,draft,12,true,approve));
            assertThatThrownBy(()->tx.execute(s->workflow.transition(101,draft,12,true,approve))).hasMessageContaining("409");
            assertThat(workflow.courses(101)).extracting(c->c.get("body")).containsExactlyInAnyOrder("原内容","能力目标");
            ObjectNode sync=json.createObjectNode().put("version","0");
            sync.putArray("tags").add("需求分析");
            tx.execute(s->catalog.sync(101,id,11,sync));
            sync.put("version","1");
            tx.execute(s->catalog.sync(101,id,11,sync));
            assertThat(catalog.tags(101,id)).isEqualTo(sync.get("tags"));
        }
    }
    private void migrate(Connection c,String file) {
        ScriptUtils.executeSqlScript(c,new EncodedResource(new ClassPathResource("db/migration/"+file),StandardCharsets.UTF_8));
    }
}
