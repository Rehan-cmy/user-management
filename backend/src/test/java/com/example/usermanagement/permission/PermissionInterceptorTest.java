package com.example.usermanagement.permission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.method.HandlerMethod;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@org.junit.jupiter.api.extension.ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PermissionInterceptorTest {
    @Mock private CachedPermissionService cachedPermissionService;
    @Mock private HttpServletRequest request;
    @Mock private HttpServletResponse response;
    @Mock private Jwt jwt;
    private PermissionInterceptor interceptor;
    private HandlerMethod annotatedHandler;
    private HandlerMethod unannotatedHandler;
    private HandlerMethod classLevelHandler;
    private HandlerMethod methodOverridesClassHandler;
    private StringWriter responseWriter;
    static class TestHandler {
        @RequirePermission("test.perm")
        public void annotatedMethod() { }
        public void unannotatedMethod() { }
        @RequirePermission("class.perm")
        public static class AnnotatedClass {
            public void method() { }
        }
        @RequirePermission("class.perm")
        public static class AnnotatedClassWithOverride {
            @RequirePermission("method.perm")
            public void method() { }
        }
    }
    @BeforeEach
    void setUp() throws Exception {
        interceptor = new PermissionInterceptor(cachedPermissionService);
        SecurityContextHolder.clearContext();
        annotatedHandler = new HandlerMethod(new TestHandler(), TestHandler.class.getMethod("annotatedMethod"));
        unannotatedHandler = new HandlerMethod(new TestHandler(), TestHandler.class.getMethod("unannotatedMethod"));
        classLevelHandler = new HandlerMethod(new TestHandler.AnnotatedClass(), TestHandler.AnnotatedClass.class.getMethod("method"));
        methodOverridesClassHandler = new HandlerMethod(new TestHandler.AnnotatedClassWithOverride(), TestHandler.AnnotatedClassWithOverride.class.getMethod("method"));
        responseWriter = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(responseWriter));
        when(request.getRequestURI()).thenReturn("/api/test");
    }
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }
    @Test
    void noAnnotation_passes() throws Exception {
        boolean result = interceptor.preHandle(request, response, unannotatedHandler);
        assertTrue(result);
        verifyNoInteractions(cachedPermissionService);
    }
    @Test
    void nonHandlerMethod_passes() throws Exception {
        boolean result = interceptor.preHandle(request, response, new Object());
        assertTrue(result);
        verifyNoInteractions(cachedPermissionService);
    }
    @Test
    void annotatedAndAllowed_passes() throws Exception {
        when(jwt.getClaimAsString("sub")).thenReturn("user-1");
        when(jwt.getClaimAsMap("realm_access")).thenReturn(Map.of("roles", List.of("ADMIN")));
        when(cachedPermissionService.isAllowed("user-1", Set.of("ADMIN"), "test.perm")).thenReturn(true);
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        boolean result = interceptor.preHandle(request, response, annotatedHandler);
        assertTrue(result);
        verify(cachedPermissionService).isAllowed("user-1", Set.of("ADMIN"), "test.perm");
    }
    @Test
    void annotatedAndDenied_returns403() throws Exception {
        when(jwt.getClaimAsString("sub")).thenReturn("user-1");
        when(jwt.getClaimAsMap("realm_access")).thenReturn(Map.of("roles", List.of("ADMIN")));
        when(cachedPermissionService.isAllowed("user-1", Set.of("ADMIN"), "test.perm")).thenReturn(false);
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        boolean result = interceptor.preHandle(request, response, annotatedHandler);
        assertFalse(result);
        verify(response).setStatus(403);
    }
    @Test
    void evaluatorThrows_returns403() throws Exception {
        when(jwt.getClaimAsString("sub")).thenReturn("user-1");
        when(jwt.getClaimAsMap("realm_access")).thenReturn(Map.of("roles", List.of("ADMIN")));
        when(cachedPermissionService.isAllowed("user-1", Set.of("ADMIN"), "test.perm")).thenThrow(new RuntimeException("boom"));
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        boolean result = interceptor.preHandle(request, response, annotatedHandler);
        assertFalse(result);
        verify(response).setStatus(403);
    }
    @Test
    void noAuthentication_returns401() throws Exception {
        SecurityContextHolder.clearContext();
        boolean result = interceptor.preHandle(request, response, annotatedHandler);
        assertFalse(result);
        verify(response).setStatus(401);
        verifyNoInteractions(cachedPermissionService);
    }
    @Test
    void requestHeadersIgnored() throws Exception {
        when(request.getHeader("X-User-Id")).thenReturn("header-user");
        when(request.getHeader("X-Roles")).thenReturn("ADMIN");
        when(request.getHeader("X-Permissions")).thenReturn("test.perm");
        when(jwt.getClaimAsString("sub")).thenReturn("jwt-user");
        when(jwt.getClaimAsMap("realm_access")).thenReturn(Map.of("roles", List.of("USER")));
        when(cachedPermissionService.isAllowed("jwt-user", Set.of("USER"), "test.perm")).thenReturn(true);
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        boolean result = interceptor.preHandle(request, response, annotatedHandler);
        assertTrue(result);
        verify(cachedPermissionService).isAllowed("jwt-user", Set.of("USER"), "test.perm");
    }
    @Test
    void classLevelAnnotation_applies() throws Exception {
        when(jwt.getClaimAsString("sub")).thenReturn("user-1");
        when(jwt.getClaimAsMap("realm_access")).thenReturn(Map.of("roles", List.of("ADMIN")));
        when(cachedPermissionService.isAllowed("user-1", Set.of("ADMIN"), "class.perm")).thenReturn(true);
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        boolean result = interceptor.preHandle(request, response, classLevelHandler);
        assertTrue(result);
        verify(cachedPermissionService).isAllowed("user-1", Set.of("ADMIN"), "class.perm");
    }
    @Test
    void methodAnnotationWinsOverClass() throws Exception {
        when(jwt.getClaimAsString("sub")).thenReturn("user-1");
        when(jwt.getClaimAsMap("realm_access")).thenReturn(Map.of("roles", List.of("ADMIN")));
        when(cachedPermissionService.isAllowed("user-1", Set.of("ADMIN"), "method.perm")).thenReturn(true);
        Authentication auth = mock(Authentication.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        boolean result = interceptor.preHandle(request, response, methodOverridesClassHandler);
        assertTrue(result);
        verify(cachedPermissionService).isAllowed("user-1", Set.of("ADMIN"), "method.perm");
    }
}