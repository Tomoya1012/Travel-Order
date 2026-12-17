package gov.lgu.hrmis.persistence;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactories;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;
import org.testcontainers.containers.PostgreSQLContainer;

/** Gives each test class its own context and schema, using Docker or an explicit test database. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ContextCustomizerFactories(PostgresIntegrationTestSupport.PostgresContextCustomizerFactory.class)
abstract class PostgresIntegrationTestSupport {

    static final class PostgresContextCustomizerFactory implements ContextCustomizerFactory {
        @Override
        public ContextCustomizer createContextCustomizer(Class<?> testClass,
                List<ContextConfigurationAttributes> configurationAttributes) {
            // The class is part of the context cache key, including for identical subclasses.
            return new PostgresContextCustomizer(testClass);
        }
    }

    private record PostgresContextCustomizer(Class<?> testClass) implements ContextCustomizer {
        @Override
        public void customizeContext(ConfigurableApplicationContext context,
                MergedContextConfiguration mergedConfiguration) {
            TestDatabase database = new TestDatabase();
            var beanFactory = context.getBeanFactory();
            String resourceName = "postgresIntegrationTestDatabase";
            beanFactory.registerSingleton(resourceName, database);
            ((DefaultSingletonBeanRegistry) beanFactory).registerDisposableBean(resourceName, database);
            // Dispose of the connection pool before removing its schema or stopping PostgreSQL.
            beanFactory.registerDependentBean(resourceName, "dataSource");
            TestPropertyValues.of(Map.of(
                    "spring.datasource.url", database.jdbcUrl,
                    "spring.datasource.username", database.username,
                    "spring.datasource.password", database.password,
                    "spring.datasource.hikari.schema", database.schema,
                    "spring.flyway.schemas", database.schema,
                    "spring.flyway.default-schema", database.schema,
                    "spring.flyway.create-schemas", "true",
                    "spring.flyway.clean-disabled", "true",
                    "spring.jpa.properties.hibernate.default_schema", database.schema))
                    .applyTo(context);
        }
    }

    private static final class TestDatabase implements DisposableBean {
        private final String schema = "hrmis_it_" + UUID.randomUUID().toString().replace("-", "");
        private final PostgreSQLContainer<?> container;
        private final String jdbcUrl;
        private final String username;
        private final String password;

        private TestDatabase() {
            String externalUrl = System.getenv("TEST_DATABASE_URL");
            if (externalUrl != null && !externalUrl.isBlank()) {
                if (!externalUrl.startsWith("jdbc:postgresql:")) {
                    throw new IllegalArgumentException("TEST_DATABASE_URL must be a PostgreSQL JDBC URL");
                }
                username = requireTestEnvironment("TEST_DATABASE_USERNAME");
                password = requireTestEnvironment("TEST_DATABASE_PASSWORD");
                jdbcUrl = externalUrl;
                container = null;
            } else {
                container = new PostgreSQLContainer<>("postgres:17.11-alpine")
                        .withDatabaseName("hrmis_test")
                        .withUsername("hrmis_test")
                        .withPassword(UUID.randomUUID().toString());
                // Deliberately fail if Docker is unavailable: selected integration tests must run.
                container.start();
                jdbcUrl = container.getJdbcUrl();
                username = container.getUsername();
                password = container.getPassword();
            }
        }

        @Override
        public void destroy() throws SQLException {
            if (container != null) {
                container.stop();
            } else {
                // This identifier is generated here; no external input enters the SQL statement.
                try (var connection = DriverManager.getConnection(jdbcUrl, username, password);
                        var statement = connection.createStatement()) {
                    statement.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
                }
            }
        }
    }

    private static String requireTestEnvironment(String variable) {
        String value = System.getenv(variable);
        if (value == null) {
            throw new IllegalStateException(variable + " must be explicitly set with TEST_DATABASE_URL");
        }
        return value;
    }
}
