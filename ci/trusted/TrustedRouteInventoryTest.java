package ci.trusted;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.SmartHiringApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = SmartHiringApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = "spring.main.web-application-type=servlet"
)
class TrustedRouteInventoryTest {
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.7-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        String fixtureMode = System.getenv("TRUSTED_FIXTURE_MODE");
        if (fixtureMode != null && !fixtureMode.isBlank()) {
            registry.add("fixture.mode", () -> fixtureMode);
        }
    }

    @Test
    void registeredApplicationRoutesMatchTrustedPolicyInput() throws Exception {
        ApplicationContext context = Holder.context;
        var routes = new ArrayList<Map<String, String>>();
        var unsupported = new TreeSet<String>();

        context.getBeansOfType(RequestMappingHandlerMapping.class).values().forEach(mapping ->
                mapping.getHandlerMethods().forEach((info, handler) -> {
                    Package handlerPackage = handler.getBeanType().getPackage();
                    if (handlerPackage == null || !handlerPackage.getName().startsWith("com.smarthiring")) {
                        return;
                    }
                    var methods = info.getMethodsCondition().getMethods();
                    var methodNames = methods.isEmpty()
                            ? List.of("ANY")
                            : methods.stream().map(Enum::name).sorted().toList();
                    for (String pattern : info.getPatternValues()) {
                        for (String method : methodNames) {
                            var route = new LinkedHashMap<String, String>();
                            route.put("method", method);
                            route.put("path", pattern);
                            route.put("handler", handler.getBeanType().getName() + "#" + handler.getMethod().getName());
                            routes.add(route);
                        }
                    }
                }));

        context.getBeansOfType(RouterFunction.class).forEach((name, bean) ->
                unsupported.add("functional-router-bean:" + name));
        context.getBeansOfType(ServletRegistrationBean.class).forEach((name, bean) -> {
            Package beanPackage = bean.getClass().getPackage();
            if (beanPackage != null && beanPackage.getName().startsWith("com.smarthiring")) {
                unsupported.add("application-servlet-registration:" + name);
            }
        });
        context.getBeansOfType(HandlerMapping.class).forEach((name, bean) -> {
            Package beanPackage = bean.getClass().getPackage();
            if (beanPackage != null
                    && beanPackage.getName().startsWith("com.smarthiring")
                    && !(bean instanceof RequestMappingHandlerMapping)) {
                unsupported.add("application-handler-mapping:" + name);
            }
        });

        routes.sort(Comparator.comparing((Map<String, String> route) -> route.get("path"))
                .thenComparing(route -> route.get("method"))
                .thenComparing(route -> route.get("handler")));
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("trusted_evidence_version", 1);
        evidence.put("routes", routes);
        evidence.put("unsupported_registrations", new ArrayList<>(unsupported));

        String target = System.getProperty("trusted.route.evidence");
        assertThat(target).as("trusted route evidence target").isNotBlank();
        Path output = Path.of(target).toAbsolutePath();
        Files.createDirectories(output.getParent());
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.toFile(), evidence);
        assertThat(unsupported).as("unsupported application route registrations").isEmpty();
    }

    @org.springframework.beans.factory.annotation.Autowired
    void captureContext(ApplicationContext context) {
        Holder.context = context;
    }

    private static final class Holder {
        private static ApplicationContext context;
    }
}
