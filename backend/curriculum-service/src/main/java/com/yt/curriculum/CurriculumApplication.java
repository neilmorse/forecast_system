package com.yt.curriculum;

import com.yt.runtime.DatabaseServiceRegistration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import javax.sql.DataSource;

@SpringBootApplication
public class CurriculumApplication {
    public static void main(String[] args) { SpringApplication.run(CurriculumApplication.class,args); }
    @Bean
    DatabaseServiceRegistration serviceRegistration(Environment environment,DataSource db) {
        return new DatabaseServiceRegistration(environment,db,"curriculum_db");
    }
}
