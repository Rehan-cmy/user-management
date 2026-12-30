package com.example.usermanagement.permission;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "permission.source", havingValue = "database", matchIfMissing = true)
public class DatabasePermissionSourceLogger {
    private static final Logger log = LoggerFactory.getLogger(DatabasePermissionSourceLogger.class);

    public DatabasePermissionSourceLogger() {
        log.info("Permission source: database");
    }
}
