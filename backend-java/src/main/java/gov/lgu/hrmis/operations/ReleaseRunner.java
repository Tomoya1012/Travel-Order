package gov.lgu.hrmis.operations;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component @Profile("prod-release")
public class ReleaseRunner implements ApplicationRunner {
    private final ConfigurableApplicationContext context;
    public ReleaseRunner(ConfigurableApplicationContext context){this.context=context;}
    @Override public void run(ApplicationArguments arguments){
        System.out.println("Release migration and schema validation completed. Apply runtime grants before starting the runtime process.");
        context.close();
    }
}
