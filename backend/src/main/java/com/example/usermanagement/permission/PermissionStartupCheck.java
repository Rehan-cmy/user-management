package com.example.usermanagement.permission;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class PermissionStartupCheck {
    private static final Logger log = LoggerFactory.getLogger(PermissionStartupCheck.class);
    private final RequestMappingHandlerMapping handlerMapping;
    private final PermissionProvider permissionProvider;

    public PermissionStartupCheck(RequestMappingHandlerMapping handlerMapping, PermissionProvider permissionProvider) {
        this.handlerMapping = handlerMapping;
        this.permissionProvider = permissionProvider;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void check() {
        Map<String, List<String>> keyToEndpoints = new HashMap<>();
        for (var entry : handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod hm = entry.getValue();
            RequirePermission ann = hm.getMethodAnnotation(RequirePermission.class);
            if (ann == null) {
                ann = hm.getBeanType().getAnnotation(RequirePermission.class);
            }
            if (ann == null) continue;
            String key = ann.value();
            String endpoint = entry.getKey().toString();
            keyToEndpoints.computeIfAbsent(key, k -> new ArrayList<>()).add(endpoint);
        }
        for (Map.Entry<String, List<String>> e : keyToEndpoints.entrySet()) {
            if (e.getValue().size() > 1) {
                throw new IllegalStateException("Duplicate @RequirePermission key '" + e.getKey() + "' used by endpoints: " + e.getValue());
            }
        }
        Set<String> activeKeys = permissionProvider.findAllActivePermissions().stream()
                .map(Permission::getPermissionKey).collect(Collectors.toSet());
        for (String key : keyToEndpoints.keySet()) {
            if (!activeKeys.contains(key)) {
                log.error("Permission key '{}' does not exist as an active permission in the permission catalog", key);
            }
        }
    }
}
