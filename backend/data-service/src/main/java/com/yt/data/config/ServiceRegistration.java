package com.yt.data.config;

import com.yt.runtime.DatabaseServiceRegistration;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;

@Component
public final class ServiceRegistration extends DatabaseServiceRegistration {
    public ServiceRegistration(Environment environment, DataSource dataSource) {
        super(environment, dataSource, "data_db");
    }
}
