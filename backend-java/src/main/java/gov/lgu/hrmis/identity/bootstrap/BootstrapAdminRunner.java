package gov.lgu.hrmis.identity.bootstrap;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Profile("bootstrap-admin")
public class BootstrapAdminRunner implements ApplicationRunner {
    private final BootstrapAdminService bootstrap;
    private final Environment environment;
    private final ConfigurableApplicationContext context;

    public BootstrapAdminRunner(BootstrapAdminService bootstrap, Environment environment,
            ConfigurableApplicationContext context) {
        this.bootstrap = bootstrap;
        this.environment = environment;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (!"none".equalsIgnoreCase(environment.getProperty("spring.main.web-application-type"))) {
            throw new IllegalStateException("Administrator bootstrap must run without a web server");
        }
        bootstrap.createInitialAdministrator(environment.getProperty("HRMIS_BOOTSTRAP_USERNAME"),
                environment.getProperty("HRMIS_BOOTSTRAP_PASSWORD"));
        System.out.println("Initial administrator created. Start the application normally to sign in.");
        context.close();
    }
}
